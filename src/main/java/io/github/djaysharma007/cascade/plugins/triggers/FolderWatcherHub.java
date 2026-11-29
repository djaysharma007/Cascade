package io.github.djaysharma007.cascade.plugins.triggers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Centralized, reusable folder-watching hub for file and folder triggers.
 * Coordinates WatchService sessions per canonical directory, handling:
 * - Temporary file and OS artifact exclusion
 * - Rapid event debouncing
 * - Virtual-thread-based file stability checking
 * - Rename pairing (pairing delete and create events reported within ~300 ms)
 * - Suppression of delete events when a rename is detected
 */
public final class FolderWatcherHub {

    private static final Logger log = LoggerFactory.getLogger(FolderWatcherHub.class);
    private static final FolderWatcherHub INSTANCE = new FolderWatcherHub();

    private final Map<Path, FolderWatchSession> sessions = new ConcurrentHashMap<>();

    public static FolderWatcherHub getInstance() {
        return INSTANCE;
    }

    public synchronized void register(Path folder, boolean recursive, FolderWatcherListener listener) {
        Objects.requireNonNull(folder, "folder must not be null");
        Objects.requireNonNull(listener, "listener must not be null");

        Path canonical = folder.toAbsolutePath().normalize();
        if (!Files.exists(canonical)) {
            try {
                Files.createDirectories(canonical);
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot create watch directory: " + canonical, e);
            }
        }
        if (!Files.isDirectory(canonical)) {
            throw new IllegalArgumentException("Watch path is not a directory: " + canonical);
        }

        FolderWatchSession session = sessions.computeIfAbsent(canonical, p -> new FolderWatchSession(p, recursive));
        session.addListener(listener);
        if (!session.isStarted()) {
            session.start();
        }
    }

    public synchronized void unregister(Path folder, FolderWatcherListener listener) {
        if (folder == null || listener == null) {
            return;
        }
        Path canonical = folder.toAbsolutePath().normalize();
        FolderWatchSession session = sessions.get(canonical);
        if (session != null) {
            session.removeListener(listener);
            if (session.isEmpty()) {
                session.stop();
                sessions.remove(canonical);
            }
        }
    }

    /**
     * Listener interface for receiving folder and file lifecycle events.
     */
    public interface FolderWatcherListener {
        default void onFileCreated(Path fileName, Path filePath, long fileSize) {}
        default void onFileModified(Path fileName, Path filePath, long fileSize, Instant modifiedAt) {}
        default void onFileRenamed(Path oldName, Path oldPath, Path fileName, Path filePath, long fileSize, Instant modifiedAt) {}
        default void onFileDeleted(Path fileName, Path filePath, Instant deletedAt) {}
        default void onFolderCreated(Path folderName, Path folderPath, Instant createdAt) {}
    }

    private record FileInfo(long size, FileTime lastModified) {}

    private record PendingDelete(Path fileName, Path filePath, long size, FileTime lastModified, long timestamp) {}

    static final class FolderWatchSession {
        private static final long DUPLICATE_WINDOW_MS = 2000L;
        private static final long STABILITY_THRESHOLD_MS = 300L;
        private static final long STABILITY_TIMEOUT_MS = 15_000L;
        private static final long POLL_INTERVAL_MS = 60L;
        private static final long RENAME_WINDOW_MS = 500L;

        private final Path rootFolder;
        private final boolean recursive;
        private final List<FolderWatcherListener> listeners = new CopyOnWriteArrayList<>();
        private final AtomicBoolean started = new AtomicBoolean(false);

        private final Map<Path, FileInfo> knownFiles = new ConcurrentHashMap<>();
        private final Map<Path, PendingDelete> pendingDeletes = new ConcurrentHashMap<>();
        private final Map<Path, Long> recentlyProcessed = new ConcurrentHashMap<>();

        private WatchService watchService;
        private Thread watcherThread;
        private ScheduledExecutorService scheduler;

        FolderWatchSession(Path rootFolder, boolean recursive) {
            this.rootFolder = rootFolder;
            this.recursive = recursive;
        }

        void addListener(FolderWatcherListener listener) {
            listeners.add(listener);
        }

        void removeListener(FolderWatcherListener listener) {
            listeners.remove(listener);
        }

        boolean isEmpty() {
            return listeners.isEmpty();
        }

        boolean isStarted() {
            return started.get();
        }

        synchronized void start() {
            if (!started.compareAndSet(false, true)) {
                return;
            }

            try {
                this.watchService = FileSystems.getDefault().newWatchService();
                registerTree(rootFolder);
                scanInitialFiles();
            } catch (IOException e) {
                started.set(false);
                throw new IllegalStateException("Failed to initialize WatchService for " + rootFolder, e);
            }

            this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "cascade-watcher-scheduler-" + rootFolder.getFileName());
                t.setDaemon(true);
                return t;
            });

            this.watcherThread = new Thread(this::pollEvents, "cascade-watcher-" + rootFolder.getFileName());
            this.watcherThread.setDaemon(true);
            this.watcherThread.start();
            log.debug("FolderWatchSession started for {}", rootFolder);
        }

        private void registerTree(Path startDir) throws IOException {
            if (recursive) {
                Files.walkFileTree(startDir, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                        dir.register(watchService,
                                StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_MODIFY,
                                StandardWatchEventKinds.ENTRY_DELETE);
                        return FileVisitResult.CONTINUE;
                    }
                });
            } else {
                startDir.register(watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                        StandardWatchEventKinds.ENTRY_DELETE);
            }
        }

        private void scanInitialFiles() {
            try {
                if (Files.exists(rootFolder)) {
                    try (var stream = Files.list(rootFolder)) {
                        stream.filter(Files::isRegularFile).forEach(p -> {
                            try {
                                long sz = Files.size(p);
                                FileTime lm = Files.getLastModifiedTime(p);
                                knownFiles.put(p.getFileName(), new FileInfo(sz, lm));
                            } catch (IOException ignored) {}
                        });
                    }
                }
            } catch (IOException ignored) {}
        }

        private void pollEvents() {
            while (started.get()) {
                WatchKey key;
                try {
                    key = watchService.take();
                } catch (Exception e) {
                    break;
                }

                Path watchDir = (Path) key.watchable();

                for (WatchEvent<?> event : key.pollEvents()) {
                    if (!started.get()) {
                        break;
                    }

                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        continue;
                    }

                    @SuppressWarnings("unchecked")
                    WatchEvent<Path> ev = (WatchEvent<Path>) event;
                    Path filename = ev.context();
                    if (filename == null || isTemporaryOrIgnored(filename)) {
                        continue;
                    }

                    Path fullPath = watchDir.resolve(filename);

                    if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
                        handleDelete(filename, fullPath);
                    } else if (kind == StandardWatchEventKinds.ENTRY_CREATE) {
                        handleCreate(filename, fullPath, watchDir);
                    } else if (kind == StandardWatchEventKinds.ENTRY_MODIFY) {
                        handleModify(filename, fullPath);
                    }
                }

                if (!key.reset()) {
                    break;
                }
            }
        }

        private void handleDelete(Path filename, Path fullPath) {
            FileInfo prevInfo = knownFiles.remove(filename);
            long oldSize = prevInfo != null ? prevInfo.size() : 0L;
            FileTime oldModified = prevInfo != null ? prevInfo.lastModified() : null;
            long now = System.currentTimeMillis();

            PendingDelete pd = new PendingDelete(filename, fullPath, oldSize, oldModified, now);
            pendingDeletes.put(filename, pd);

            // Schedule delayed notification. If paired as a rename before RENAME_WINDOW_MS,
            // pendingDeletes.remove(filename) will return null and onFileDeleted will NOT fire.
            scheduler.schedule(() -> {
                PendingDelete unhandled = pendingDeletes.remove(filename);
                if (unhandled != null && started.get()) {
                    Instant deletedAt = Instant.now();
                    log.debug("Dispatching file deleted for: {}", unhandled.filePath());
                    for (FolderWatcherListener l : listeners) {
                        try {
                            l.onFileDeleted(unhandled.fileName(), unhandled.filePath(), deletedAt);
                        } catch (Exception e) {
                            log.warn("Error notifying listener of file deleted", e);
                        }
                    }
                }
            }, RENAME_WINDOW_MS, TimeUnit.MILLISECONDS);
        }

        private void handleCreate(Path filename, Path fullPath, Path watchDir) {
            if (Files.isDirectory(fullPath)) {
                if (recursive) {
                    try {
                        fullPath.register(watchService,
                                StandardWatchEventKinds.ENTRY_CREATE,
                                StandardWatchEventKinds.ENTRY_MODIFY,
                                StandardWatchEventKinds.ENTRY_DELETE);
                    } catch (IOException e) {
                        log.warn("Failed to watch new subdirectory: {}", fullPath, e);
                    }
                }
                Instant createdAt = Instant.now();
                log.debug("Dispatching folder created for: {}", fullPath);
                for (FolderWatcherListener l : listeners) {
                    try {
                        l.onFolderCreated(filename, fullPath, createdAt);
                    } catch (Exception e) {
                        log.warn("Error notifying listener of folder created", e);
                    }
                }
                return;
            }

            // Regular file creation
            Path canonical = fullPath.toAbsolutePath().normalize();
            long now = System.currentTimeMillis();
            Long lastTime = recentlyProcessed.get(canonical);
            if (lastTime != null && (now - lastTime) < DUPLICATE_WINDOW_MS) {
                return;
            }
            recentlyProcessed.put(canonical, now);
            pruneRecentCache(now);

            Thread.ofVirtual().name("cascade-file-stabilizer-" + filename).start(() -> {
                processCreatedFile(filename, fullPath);
            });
        }

        private void processCreatedFile(Path filename, Path fullPath) {
            if (!waitForStability(fullPath)) {
                return;
            }
            if (!started.get() || !Files.exists(fullPath)) {
                return;
            }

            long size = 0L;
            Instant modifiedAt = Instant.now();
            try {
                size = Files.size(fullPath);
                modifiedAt = Files.getLastModifiedTime(fullPath).toInstant();
                knownFiles.put(filename, new FileInfo(size, FileTime.from(modifiedAt)));
            } catch (IOException ignored) {}

            // Check if there is a pending delete within the rename window
            PendingDelete matchedDelete = findMatchingPendingDelete(size);
            if (matchedDelete != null) {
                pendingDeletes.remove(matchedDelete.fileName());
                log.info("Detected file rename: {} -> {} ({} bytes)",
                        matchedDelete.filePath(), fullPath, size);
                for (FolderWatcherListener l : listeners) {
                    try {
                        l.onFileRenamed(matchedDelete.fileName(), matchedDelete.filePath(),
                                filename, fullPath, size, modifiedAt);
                    } catch (Exception e) {
                        log.warn("Error notifying listener of file rename", e);
                    }
                }
            } else {
                log.info("Detected new file creation: {} ({} bytes)", fullPath, size);
                for (FolderWatcherListener l : listeners) {
                    try {
                        l.onFileCreated(filename, fullPath, size);
                    } catch (Exception e) {
                        log.warn("Error notifying listener of file creation", e);
                    }
                }
            }
        }

        private PendingDelete findMatchingPendingDelete(long createdSize) {
            long now = System.currentTimeMillis();
            PendingDelete candidate = null;
            for (PendingDelete pd : pendingDeletes.values()) {
                if ((now - pd.timestamp()) <= (RENAME_WINDOW_MS + 200L)) {
                    if (pd.size() > 0 && pd.size() == createdSize) {
                        return pd;
                    }
                    if (candidate == null) {
                        candidate = pd;
                    }
                }
            }
            // If only one delete happened recently, match it even if size was not pre-cached
            if (pendingDeletes.size() == 1 && candidate != null) {
                return candidate;
            }
            return null;
        }

        private void handleModify(Path filename, Path fullPath) {
            if (Files.isDirectory(fullPath)) {
                return;
            }
            Path canonical = fullPath.toAbsolutePath().normalize();
            long now = System.currentTimeMillis();
            Long lastTime = recentlyProcessed.get(canonical);
            if (lastTime != null && (now - lastTime) < DUPLICATE_WINDOW_MS) {
                return;
            }
            recentlyProcessed.put(canonical, now);
            pruneRecentCache(now);

            Thread.ofVirtual().name("cascade-file-modify-stabilizer-" + filename).start(() -> {
                processModifiedFile(filename, fullPath);
            });
        }

        private void processModifiedFile(Path filename, Path fullPath) {
            if (!waitForStability(fullPath)) {
                return;
            }
            if (!started.get() || !Files.exists(fullPath)) {
                return;
            }

            long size = 0L;
            Instant modifiedAt = Instant.now();
            try {
                size = Files.size(fullPath);
                modifiedAt = Files.getLastModifiedTime(fullPath).toInstant();
                knownFiles.put(filename, new FileInfo(size, FileTime.from(modifiedAt)));
            } catch (IOException ignored) {}

            log.info("Detected file modification: {} ({} bytes)", fullPath, size);
            for (FolderWatcherListener l : listeners) {
                try {
                    l.onFileModified(filename, fullPath, size, modifiedAt);
                } catch (Exception e) {
                    log.warn("Error notifying listener of file modified", e);
                }
            }
        }

        private boolean waitForStability(Path path) {
            long start = System.currentTimeMillis();
            long lastSize = -1;
            FileTime lastModified = null;
            long stableSince = -1;

            while (started.get() && (System.currentTimeMillis() - start) < STABILITY_TIMEOUT_MS) {
                if (!Files.exists(path)) {
                    try {
                        Thread.sleep(POLL_INTERVAL_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                    continue;
                }

                try {
                    long currentSize = Files.size(path);
                    FileTime currentModified = Files.getLastModifiedTime(path);

                    boolean readable = false;
                    try (InputStream in = Files.newInputStream(path, StandardOpenOption.READ)) {
                        readable = true;
                    } catch (IOException e) {
                        readable = false;
                    }

                    long now = System.currentTimeMillis();
                    if (readable && currentSize == lastSize && Objects.equals(currentModified, lastModified)) {
                        if (stableSince == -1) {
                            stableSince = now;
                        } else if (now - stableSince >= STABILITY_THRESHOLD_MS) {
                            return true;
                        }
                    } else {
                        lastSize = currentSize;
                        lastModified = currentModified;
                        stableSince = readable ? now : -1;
                    }

                    Thread.sleep(POLL_INTERVAL_MS);
                } catch (IOException e) {
                    stableSince = -1;
                    try {
                        Thread.sleep(POLL_INTERVAL_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }

            try (InputStream in = Files.newInputStream(path, StandardOpenOption.READ)) {
                return true;
            } catch (IOException e) {
                return false;
            }
        }

        private boolean isTemporaryOrIgnored(Path filename) {
            String name = filename.toString().toLowerCase();
            if (name.startsWith(".") || name.startsWith("~")) {
                return true;
            }
            if (name.endsWith(".tmp") || name.endsWith(".crdownload") || name.endsWith(".part") || name.endsWith("~")) {
                return true;
            }
            return name.equals("thumbs.db") || name.equals("desktop.ini");
        }

        private void pruneRecentCache(long now) {
            recentlyProcessed.entrySet().removeIf(entry -> (now - entry.getValue()) > 30_000L);
        }

        synchronized void stop() {
            if (!started.compareAndSet(true, false)) {
                return;
            }
            listeners.clear();
            if (watchService != null) {
                try {
                    watchService.close();
                } catch (IOException ignored) {}
                watchService = null;
            }
            if (watcherThread != null) {
                watcherThread.interrupt();
                watcherThread = null;
            }
            if (scheduler != null) {
                scheduler.shutdownNow();
                scheduler = null;
            }
            knownFiles.clear();
            pendingDeletes.clear();
            recentlyProcessed.clear();
            log.debug("FolderWatchSession stopped for {}", rootFolder);
        }
    }
}

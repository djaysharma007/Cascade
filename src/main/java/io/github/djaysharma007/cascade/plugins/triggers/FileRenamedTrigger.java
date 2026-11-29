package io.github.djaysharma007.cascade.plugins.triggers;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Plugin;
import io.github.djaysharma007.cascade.core.PluginCategory;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Watches a filesystem folder and fires events when files are renamed.
 * Reliably pairs delete + create events occurring within ~300 ms on Windows,
 * suppressing unrelated deletes/creates.
 */
@Plugin(id = "file-renamed", displayName = "File renamed", category = PluginCategory.TRIGGER)
public final class FileRenamedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(FileRenamedTrigger.class);

    private final Path folder;
    private final boolean recursive;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile TriggerListener listener;
    private FolderWatcherHub.FolderWatcherListener internalListener;

    public FileRenamedTrigger(String folderPath, boolean recursive) {
        Objects.requireNonNull(folderPath, "folderPath must not be null");
        if (folderPath.isBlank()) {
            throw new IllegalArgumentException("folderPath must not be blank");
        }
        this.folder = Path.of(folderPath);
        this.recursive = recursive;
    }

    @Override
    public synchronized void start(TriggerListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("FileRenamedTrigger already started");
        }
        this.listener = listener;

        this.internalListener = new FolderWatcherHub.FolderWatcherListener() {
            @Override
            public void onFileRenamed(Path oldName, Path oldPath, Path fileName, Path filePath, long fileSize, Instant modifiedAt) {
                TriggerListener current = FileRenamedTrigger.this.listener;
                if (current != null && started.get()) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("oldName", oldName.toString());
                    payload.put("oldPath", oldPath.toAbsolutePath().toString());
                    payload.put("fileName", fileName.toString());
                    payload.put("filePath", filePath.toAbsolutePath().toString());
                    payload.put("fileSize", fileSize);
                    payload.put("modifiedAt", modifiedAt.toString());

                    try {
                        log.info("FileRenamedTrigger firing event for: {} -> {}", oldName, fileName);
                        current.onEvent(Event.of(payload));
                    } catch (Exception ex) {
                        log.warn("Error notifying listener in FileRenamedTrigger", ex);
                    }
                }
            }
        };

        FolderWatcherHub.getInstance().register(folder, recursive, internalListener);
        log.debug("FileRenamedTrigger started watching: {}", folder);
    }

    @Override
    public synchronized void stop() {
        if (!started.compareAndSet(true, false)) {
            return;
        }
        this.listener = null;
        if (internalListener != null) {
            FolderWatcherHub.getInstance().unregister(folder, internalListener);
            internalListener = null;
        }
        log.debug("FileRenamedTrigger stopped for: {}", folder);
    }
}

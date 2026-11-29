package io.github.djaysharma007.cascade.plugins.triggers;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Plugin;
import io.github.djaysharma007.cascade.core.PluginCategory;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Watches a filesystem folder and fires events when files are created.
 * Uses FolderWatcherHub to ensure files are stabilized, temporary files/artifacts are excluded,
 * and duplicates are suppressed.
 */
@Plugin(id = "file-created", displayName = "File created", category = PluginCategory.TRIGGER)
public final class FileCreatedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(FileCreatedTrigger.class);

    private final Path folder;
    private final boolean recursive;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile TriggerListener listener;
    private FolderWatcherHub.FolderWatcherListener internalListener;

    public FileCreatedTrigger(String folderPath, boolean recursive) {
        Objects.requireNonNull(folderPath, "folderPath must not be null");
        this.folder = Path.of(folderPath);
        this.recursive = recursive;
    }

    @Override
    public synchronized void start(TriggerListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("FileCreatedTrigger already started");
        }
        if (!Files.isDirectory(folder)) {
            started.set(false);
            throw new IllegalArgumentException("Watch path is not an existing directory: " + folder);
        }
        this.listener = listener;

        this.internalListener = new FolderWatcherHub.FolderWatcherListener() {
            @Override
            public void onFileCreated(Path fileName, Path filePath, long fileSize) {
                TriggerListener current = FileCreatedTrigger.this.listener;
                if (current != null && started.get()) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("fileName", fileName.toString());
                    payload.put("filePath", filePath.toAbsolutePath().toString());
                    payload.put("fileSize", fileSize);

                    try {
                        log.info("FileCreatedTrigger firing event for stable file: {} ({} bytes)", filePath, fileSize);
                        current.onEvent(Event.of(payload));
                    } catch (Exception ex) {
                        log.warn("Error in listener on FileCreatedTrigger", ex);
                    }
                }
            }
        };

        FolderWatcherHub.getInstance().register(folder, recursive, internalListener);
        log.debug("FileCreatedTrigger watching {}", folder);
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
        log.debug("FileCreatedTrigger stopped for: {}", folder);
    }
}

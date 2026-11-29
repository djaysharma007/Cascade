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
 * Watches a filesystem folder and fires events when files are deleted.
 * If a rename is detected, the delete half is suppressed so FileDeletedTrigger does not fire.
 */
@Plugin(id = "file-deleted", displayName = "File deleted", category = PluginCategory.TRIGGER)
public final class FileDeletedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(FileDeletedTrigger.class);

    private final Path folder;
    private final boolean recursive;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile TriggerListener listener;
    private FolderWatcherHub.FolderWatcherListener internalListener;

    public FileDeletedTrigger(String folderPath, boolean recursive) {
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
            throw new IllegalStateException("FileDeletedTrigger already started");
        }
        this.listener = listener;

        this.internalListener = new FolderWatcherHub.FolderWatcherListener() {
            @Override
            public void onFileDeleted(Path fileName, Path filePath, Instant deletedAt) {
                TriggerListener current = FileDeletedTrigger.this.listener;
                if (current != null && started.get()) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("fileName", fileName.toString());
                    payload.put("filePath", filePath.toAbsolutePath().toString());
                    payload.put("deletedAt", deletedAt.toString());

                    try {
                        log.info("FileDeletedTrigger firing event for: {}", fileName);
                        current.onEvent(Event.of(payload));
                    } catch (Exception ex) {
                        log.warn("Error notifying listener in FileDeletedTrigger", ex);
                    }
                }
            }
        };

        FolderWatcherHub.getInstance().register(folder, recursive, internalListener);
        log.debug("FileDeletedTrigger started watching: {}", folder);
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
        log.debug("FileDeletedTrigger stopped for: {}", folder);
    }
}

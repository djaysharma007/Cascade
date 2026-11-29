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
 * Watches a folder for file modification events.
 * Uses FolderWatcherHub to wait for files to finish writing and stabilize, and suppress duplicates.
 */
@Plugin(id = "file-modified", displayName = "File modified", category = PluginCategory.TRIGGER)
public final class FileModifiedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(FileModifiedTrigger.class);

    private final Path folder;
    private final boolean recursive;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile TriggerListener listener;
    private FolderWatcherHub.FolderWatcherListener internalListener;

    public FileModifiedTrigger(String folderPath, boolean recursive) {
        Objects.requireNonNull(folderPath, "folderPath must not be null");
        this.folder = Path.of(folderPath);
        this.recursive = recursive;
    }

    @Override
    public synchronized void start(TriggerListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("FileModifiedTrigger already started");
        }
        this.listener = listener;

        this.internalListener = new FolderWatcherHub.FolderWatcherListener() {
            @Override
            public void onFileModified(Path fileName, Path filePath, long fileSize, Instant modifiedAt) {
                TriggerListener current = FileModifiedTrigger.this.listener;
                if (current != null && started.get()) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("fileName", fileName.toString());
                    payload.put("filePath", filePath.toAbsolutePath().toString());
                    payload.put("fileSize", fileSize);
                    payload.put("modifiedAt", modifiedAt.toString());

                    try {
                        log.info("FileModifiedTrigger firing event for modified file: {}", filePath);
                        current.onEvent(Event.of(payload));
                    } catch (Exception ex) {
                        log.warn("Error in listener on FileModifiedTrigger", ex);
                    }
                }
            }
        };

        FolderWatcherHub.getInstance().register(folder, recursive, internalListener);
        log.info("FileModifiedTrigger started on {}", folder);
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
        log.info("FileModifiedTrigger stopped");
    }
}

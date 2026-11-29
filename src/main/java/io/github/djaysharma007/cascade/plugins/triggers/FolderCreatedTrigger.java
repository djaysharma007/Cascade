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
 * Watches a filesystem folder and fires events when new directories are created.
 */
@Plugin(id = "folder-created", displayName = "Folder created", category = PluginCategory.TRIGGER)
public final class FolderCreatedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(FolderCreatedTrigger.class);

    private final Path folder;
    private final boolean recursive;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile TriggerListener listener;
    private FolderWatcherHub.FolderWatcherListener internalListener;

    public FolderCreatedTrigger(String folderPath, boolean recursive) {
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
            throw new IllegalStateException("FolderCreatedTrigger already started");
        }
        this.listener = listener;

        this.internalListener = new FolderWatcherHub.FolderWatcherListener() {
            @Override
            public void onFolderCreated(Path folderName, Path folderPath, Instant createdAt) {
                TriggerListener current = FolderCreatedTrigger.this.listener;
                if (current != null && started.get()) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("folderName", folderName.toString());
                    payload.put("folderPath", folderPath.toAbsolutePath().toString());
                    payload.put("createdAt", createdAt.toString());

                    try {
                        log.info("FolderCreatedTrigger firing event for: {}", folderName);
                        current.onEvent(Event.of(payload));
                    } catch (Exception ex) {
                        log.warn("Error notifying listener in FolderCreatedTrigger", ex);
                    }
                }
            }
        };

        FolderWatcherHub.getInstance().register(folder, recursive, internalListener);
        log.debug("FolderCreatedTrigger started watching: {}", folder);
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
        log.debug("FolderCreatedTrigger stopped for: {}", folder);
    }
}

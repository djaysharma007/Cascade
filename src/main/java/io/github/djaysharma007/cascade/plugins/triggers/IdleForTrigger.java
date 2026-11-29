package io.github.djaysharma007.cascade.plugins.triggers;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Plugin;
import io.github.djaysharma007.cascade.core.PluginCategory;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fires when the user has been idle (no keyboard/mouse input) for the specified minutes,
 * then resets and only fires again after the user becomes active and then idle again.
 */
@Plugin(id = "idle-for", displayName = "Idle for", category = PluginCategory.TRIGGER)
public final class IdleForTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(IdleForTrigger.class);

    private final long minutes;
    private final IdleTimeProvider idleTimeProvider;
    private final long pollIntervalMs;

    private final AtomicBoolean started = new AtomicBoolean(false);
    private boolean fired = false;
    private ScheduledExecutorService scheduler;
    private volatile TriggerListener listener;

    public IdleForTrigger(long minutes) {
        this(minutes, new WindowsFfmIdleTimeProvider(), 1000L);
    }

    public IdleForTrigger(long minutes, IdleTimeProvider idleTimeProvider, long pollIntervalMs) {
        if (minutes < 1 || minutes > 1440) {
            throw new IllegalArgumentException("minutes must be between 1 and 1440 (got " + minutes + ")");
        }
        this.minutes = minutes;
        this.idleTimeProvider = Objects.requireNonNull(idleTimeProvider, "idleTimeProvider must not be null");
        this.pollIntervalMs = Math.max(50L, pollIntervalMs);
    }

    @Override
    public synchronized void start(TriggerListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("IdleForTrigger already started");
        }
        this.listener = listener;
        this.fired = false;

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "cascade-idle-monitor");
            t.setDaemon(true);
            return t;
        });

        scheduler.scheduleWithFixedDelay(this::checkIdleStatus, pollIntervalMs, pollIntervalMs, TimeUnit.MILLISECONDS);
        log.debug("IdleForTrigger started for {} minutes", minutes);
    }

    private void checkIdleStatus() {
        if (!started.get()) {
            return;
        }

        long idleMs = idleTimeProvider.getIdleTimeMillis();
        long targetMs = minutes * 60_000L;

        if (!fired && idleMs >= targetMs) {
            fired = true;
            TriggerListener current = this.listener;
            if (current != null && started.get()) {
                Map<String, Object> payload = new HashMap<>();
                payload.put("idleMinutes", minutes);
                payload.put("firedAt", Instant.now().toString());

                log.info("Idle threshold of {} minutes reached (idle: {} ms). Firing trigger.", minutes, idleMs);
                try {
                    current.onEvent(Event.of(payload));
                } catch (Exception e) {
                    log.warn("Error notifying listener in IdleForTrigger", e);
                }
            }
        } else if (fired && idleMs < targetMs) {
            // User resumed activity! Reset trigger so next idle interval will fire again.
            log.debug("User activity resumed (idle dropped to {} ms). Resetting IdleForTrigger.", idleMs);
            fired = false;
        }
    }

    @Override
    public synchronized void stop() {
        if (!started.compareAndSet(true, false)) {
            return;
        }
        this.listener = null;
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        this.fired = false;
        log.debug("IdleForTrigger stopped");
    }
}

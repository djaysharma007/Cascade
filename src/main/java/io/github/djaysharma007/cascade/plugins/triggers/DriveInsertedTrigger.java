package io.github.djaysharma007.cascade.plugins.triggers;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Plugin;
import io.github.djaysharma007.cascade.core.PluginCategory;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Detects USB drives or external storage mounted on the system.
 */
@Plugin(id = "drive-inserted", displayName = "Drive inserted", category = PluginCategory.TRIGGER)
public final class DriveInsertedTrigger implements Trigger {

    private static final Logger log = LoggerFactory.getLogger(DriveInsertedTrigger.class);

    private final String driveType;
    private final String volumeLabel;
    private final DriveScanner scanner;
    private final long pollIntervalMs;

    private final AtomicBoolean started = new AtomicBoolean(false);
    private final Set<String> knownRoots = new HashSet<>();
    private ScheduledExecutorService scheduler;
    private volatile TriggerListener listener;

    public DriveInsertedTrigger(String driveType, String volumeLabel) {
        this(driveType, volumeLabel, new SystemDriveScanner(), 2000L);
    }

    public DriveInsertedTrigger(String driveType, String volumeLabel, DriveScanner scanner, long pollIntervalMs) {
        String dt = driveType == null || driveType.isBlank() ? "removable" : driveType.trim().toLowerCase();
        if (!dt.equals("removable") && !dt.equals("fixed") && !dt.equals("all")) {
            throw new IllegalArgumentException("driveType must be 'removable', 'fixed', or 'all'");
        }
        this.driveType = dt;
        this.volumeLabel = volumeLabel == null || volumeLabel.isBlank() ? "*" : volumeLabel.trim();
        this.scanner = Objects.requireNonNull(scanner, "scanner must not be null");
        this.pollIntervalMs = Math.max(100L, pollIntervalMs);
    }

    @Override
    public synchronized void start(TriggerListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("DriveInsertedTrigger already started");
        }
        this.listener = listener;

        // Populate initial roots
        try {
            List<DriveScanner.DriveInfo> initial = scanner.scanDrives();
            for (DriveScanner.DriveInfo di : initial) {
                knownRoots.add(di.root());
            }
        } catch (Exception e) {
            log.warn("Failed initial drive scan: {}", e.getMessage());
        }

        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "cascade-drive-scanner");
            t.setDaemon(true);
            return t;
        });

        scheduler.scheduleWithFixedDelay(this::pollDrives, pollIntervalMs, pollIntervalMs, TimeUnit.MILLISECONDS);
        log.debug("DriveInsertedTrigger started with initial roots: {}", knownRoots);
    }

    private void pollDrives() {
        if (!started.get()) {
            return;
        }

        List<DriveScanner.DriveInfo> currentDrives;
        try {
            currentDrives = scanner.scanDrives();
        } catch (Exception e) {
            log.debug("Error during drive scan poll: {}", e.getMessage());
            return;
        }

        Set<String> currentRoots = currentDrives.stream().map(DriveScanner.DriveInfo::root).collect(Collectors.toSet());

        for (DriveScanner.DriveInfo drive : currentDrives) {
            if (!knownRoots.contains(drive.root())) {
                log.info("Detected new drive insertion: {} ({})", drive.root(), drive.volumeLabel());
                if (matchesType(drive.driveType()) && matchesLabel(drive.volumeLabel())) {
                    fireEvent(drive);
                }
            }
        }

        knownRoots.clear();
        knownRoots.addAll(currentRoots);
    }

    private boolean matchesType(String detectedType) {
        if (driveType.equals("all")) {
            return true;
        }
        return driveType.equalsIgnoreCase(detectedType);
    }

    private boolean matchesLabel(String detectedLabel) {
        if (volumeLabel.equals("*")) {
            return true;
        }
        String regex = "\\Q" + volumeLabel.replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q") + "\\E";
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(detectedLabel).matches();
    }

    private void fireEvent(DriveScanner.DriveInfo drive) {
        TriggerListener current = this.listener;
        if (current != null && started.get()) {
            Map<String, Object> payload = new HashMap<>();
            payload.put("driveRoot", drive.root());
            payload.put("volumeLabel", drive.volumeLabel());
            payload.put("totalBytes", drive.totalBytes());
            payload.put("usableBytes", drive.usableBytes());

            try {
                current.onEvent(Event.of(payload));
            } catch (Exception e) {
                log.warn("Error notifying listener in DriveInsertedTrigger", e);
            }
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
        knownRoots.clear();
        log.debug("DriveInsertedTrigger stopped");
    }
}

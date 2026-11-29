package io.github.djaysharma007.cascade.plugins;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerContractTest;
import io.github.djaysharma007.cascade.plugins.triggers.DriveInsertedTrigger;
import io.github.djaysharma007.cascade.plugins.triggers.DriveScanner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DriveInsertedTriggerTest extends TriggerContractTest {

    @Override
    protected Trigger createTrigger() {
        return new DriveInsertedTrigger("removable", "*");
    }

    @Test
    void validatesParameters() {
        assertThatThrownBy(() -> new DriveInsertedTrigger("invalid_drive_type", "*"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsInsertedDriveAndFiresWithRequiredPayloadKeys() throws Exception {
        FakeDriveScanner fakeScanner = new FakeDriveScanner();
        fakeScanner.addDrive(new DriveScanner.DriveInfo("C:\\", "OS_DISK", "fixed", 500_000_000_000L, 200_000_000_000L));

        DriveInsertedTrigger trigger = new DriveInsertedTrigger("removable", "*", fakeScanner, 50L);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();

        trigger.start(event -> {
            received.add(event);
            latch.countDown();
        });

        // Simulate plugging in a removable USB drive
        fakeScanner.addDrive(new DriveScanner.DriveInfo("E:\\", "USB_FLASH", "removable", 32_000_000_000L, 28_000_000_000L));

        boolean fired = latch.await(3, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(fired).as("DriveInsertedTrigger should fire when removable drive is inserted").isTrue();
        assertThat(received).hasSize(1);

        Event event = received.getFirst();
        assertThat(event.payload()).containsKeys("driveRoot", "volumeLabel", "totalBytes", "usableBytes");
        assertThat(event.payload().get("driveRoot")).isEqualTo("E:\\");
        assertThat(event.payload().get("volumeLabel")).isEqualTo("USB_FLASH");
        assertThat(event.payload().get("totalBytes")).isEqualTo(32_000_000_000L);
        assertThat(event.payload().get("usableBytes")).isEqualTo(28_000_000_000L);
    }

    @Test
    void filtersByVolumeLabelGlob() throws Exception {
        FakeDriveScanner fakeScanner = new FakeDriveScanner();
        fakeScanner.addDrive(new DriveScanner.DriveInfo("C:\\", "OS", "fixed", 100L, 50L));

        // Only matches volume labels starting with "BACKUP"
        DriveInsertedTrigger trigger = new DriveInsertedTrigger("all", "BACKUP*", fakeScanner, 50L);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();

        trigger.start(event -> {
            received.add(event);
            latch.countDown();
        });

        // Insert non-matching drive
        fakeScanner.addDrive(new DriveScanner.DriveInfo("D:\\", "WORK", "removable", 100L, 50L));
        Thread.sleep(150);
        assertThat(received).isEmpty();

        // Insert matching drive
        fakeScanner.addDrive(new DriveScanner.DriveInfo("E:\\", "BACKUP_2026", "removable", 100L, 50L));
        boolean fired = latch.await(3, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(fired).isTrue();
        assertThat(received).hasSize(1);
        assertThat(received.getFirst().payload().get("volumeLabel")).isEqualTo("BACKUP_2026");
    }

    private static final class FakeDriveScanner implements DriveScanner {
        private final List<DriveInfo> drives = new ArrayList<>();

        synchronized void addDrive(DriveInfo drive) {
            drives.add(drive);
        }

        @Override
        public synchronized List<DriveInfo> scanDrives() {
            return new ArrayList<>(drives);
        }
    }
}

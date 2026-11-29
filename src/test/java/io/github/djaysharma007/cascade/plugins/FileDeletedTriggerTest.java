package io.github.djaysharma007.cascade.plugins;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerContractTest;
import io.github.djaysharma007.cascade.plugins.triggers.FileDeletedTrigger;
import io.github.djaysharma007.cascade.plugins.triggers.FileRenamedTrigger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileDeletedTriggerTest extends TriggerContractTest {

    @TempDir
    Path tempFolder;

    @Override
    protected Trigger createTrigger() {
        return new FileDeletedTrigger(tempFolder.toString(), false);
    }

    @Test
    void validatesParameters() {
        assertThatThrownBy(() -> new FileDeletedTrigger(null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FileDeletedTrigger("", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileDeletedTrigger("   ", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsFileDeletionAndFiresWithRequiredPayloadKeys() throws Exception {
        Path watchedDir = tempFolder.resolve("watched_deletes");
        Files.createDirectories(watchedDir);

        Path testFile = watchedDir.resolve("to-delete.txt");
        Files.writeString(testFile, "Temporary delete test");

        FileDeletedTrigger trigger = new FileDeletedTrigger(watchedDir.toString(), false);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();

        trigger.start(event -> {
            received.add(event);
            latch.countDown();
        });

        Thread.sleep(300);
        Files.delete(testFile);

        boolean fired = latch.await(6, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(fired).as("FileDeletedTrigger should fire upon file deletion").isTrue();
        assertThat(received).isNotEmpty();

        Event event = received.getFirst();
        assertThat(event.payload()).containsKeys("fileName", "filePath", "deletedAt");
        assertThat(event.payload().get("fileName")).isEqualTo("to-delete.txt");
    }

    @Test
    void suppressesDeleteWhenRenameIsDetected() throws Exception {
        Path watchedDir = tempFolder.resolve("watched_suppression");
        Files.createDirectories(watchedDir);

        Path initialFile = watchedDir.resolve("rename-me.txt");
        Files.writeString(initialFile, "File content for suppression testing.");

        FileDeletedTrigger deleteTrigger = new FileDeletedTrigger(watchedDir.toString(), false);
        FileRenamedTrigger renameTrigger = new FileRenamedTrigger(watchedDir.toString(), false);

        CountDownLatch renameLatch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> deleteEvents = new CopyOnWriteArrayList<>();
        CopyOnWriteArrayList<Event> renameEvents = new CopyOnWriteArrayList<>();

        deleteTrigger.start(deleteEvents::add);
        renameTrigger.start(event -> {
            renameEvents.add(event);
            renameLatch.countDown();
        });

        Thread.sleep(300);

        Path renamedFile = watchedDir.resolve("renamed-target.txt");
        Files.move(initialFile, renamedFile);

        boolean renameFired = renameLatch.await(6, TimeUnit.SECONDS);
        // Wait a little longer to ensure delete is not fired after rename window
        Thread.sleep(800);

        deleteTrigger.stop();
        renameTrigger.stop();

        assertThat(renameFired).as("Rename trigger should fire").isTrue();
        assertThat(renameEvents).hasSize(1);
        assertThat(deleteEvents).as("FileDeletedTrigger must suppress delete half when rename is detected").isEmpty();
    }
}

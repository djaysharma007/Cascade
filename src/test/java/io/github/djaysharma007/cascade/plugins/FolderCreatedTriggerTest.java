package io.github.djaysharma007.cascade.plugins;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerContractTest;
import io.github.djaysharma007.cascade.plugins.triggers.FolderCreatedTrigger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FolderCreatedTriggerTest extends TriggerContractTest {

    @TempDir
    Path tempFolder;

    @Override
    protected Trigger createTrigger() {
        return new FolderCreatedTrigger(tempFolder.toString(), false);
    }

    @Test
    void validatesParameters() {
        assertThatThrownBy(() -> new FolderCreatedTrigger(null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FolderCreatedTrigger("", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FolderCreatedTrigger("   ", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsDirectoryCreationAndFiresWithRequiredPayloadKeys() throws Exception {
        Path watchedDir = tempFolder.resolve("watched_dirs");
        Files.createDirectories(watchedDir);

        FolderCreatedTrigger trigger = new FolderCreatedTrigger(watchedDir.toString(), false);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();

        trigger.start(event -> {
            received.add(event);
            latch.countDown();
        });

        Thread.sleep(300);

        Path newSubDir = watchedDir.resolve("NewProjectSubfolder");
        Files.createDirectory(newSubDir);

        boolean fired = latch.await(6, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(fired).as("FolderCreatedTrigger should fire when directory is created").isTrue();
        assertThat(received).isNotEmpty();

        Event event = received.getFirst();
        assertThat(event.payload()).containsKeys("folderName", "folderPath", "createdAt");
        assertThat(event.payload().get("folderName")).isEqualTo("NewProjectSubfolder");
    }
}

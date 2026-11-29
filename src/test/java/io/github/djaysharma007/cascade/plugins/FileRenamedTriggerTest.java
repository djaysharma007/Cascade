package io.github.djaysharma007.cascade.plugins;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerContractTest;
import io.github.djaysharma007.cascade.plugins.triggers.FileRenamedTrigger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileRenamedTriggerTest extends TriggerContractTest {

    @TempDir
    Path tempFolder;

    @Override
    protected Trigger createTrigger() {
        return new FileRenamedTrigger(tempFolder.toString(), false);
    }

    @Test
    void validatesParameters() {
        assertThatThrownBy(() -> new FileRenamedTrigger(null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FileRenamedTrigger("", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FileRenamedTrigger("   ", false))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detectsRenameAndFiresWithRequiredPayloadKeys() throws Exception {
        Path watchedDir = tempFolder.resolve("watched_renames");
        Files.createDirectories(watchedDir);

        FileRenamedTrigger trigger = new FileRenamedTrigger(watchedDir.toString(), false);
        CountDownLatch latch = new CountDownLatch(1);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();

        trigger.start(event -> {
            received.add(event);
            latch.countDown();
        });

        // Give watch service a moment to register
        Thread.sleep(200);

        Path initialFile = watchedDir.resolve("original-document.txt");
        Files.writeString(initialFile, "Content for rename verification testing.");

        // Allow initial file creation to be registered and cached
        Thread.sleep(400);

        Path renamedFile = watchedDir.resolve("renamed-document.txt");
        Files.move(initialFile, renamedFile);

        boolean fired = latch.await(6, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(fired).as("FileRenamedTrigger should fire within timeout").isTrue();
        assertThat(received).isNotEmpty();

        Event event = received.getFirst();
        assertThat(event.payload()).containsKeys("oldName", "oldPath", "fileName", "filePath", "fileSize", "modifiedAt");
        assertThat(event.payload().get("oldName")).isEqualTo("original-document.txt");
        assertThat(event.payload().get("fileName")).isEqualTo("renamed-document.txt");
        assertThat((Long) event.payload().get("fileSize")).isGreaterThan(0L);
    }
}

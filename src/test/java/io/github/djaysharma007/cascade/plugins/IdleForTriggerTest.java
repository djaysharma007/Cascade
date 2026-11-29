package io.github.djaysharma007.cascade.plugins;

import io.github.djaysharma007.cascade.core.Event;
import io.github.djaysharma007.cascade.core.Trigger;
import io.github.djaysharma007.cascade.core.TriggerContractTest;
import io.github.djaysharma007.cascade.plugins.triggers.IdleForTrigger;
import io.github.djaysharma007.cascade.plugins.triggers.IdleTimeProvider;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdleForTriggerTest extends TriggerContractTest {

    @Override
    protected Trigger createTrigger() {
        return new IdleForTrigger(5);
    }

    @Test
    void validatesParameters() {
        assertThatThrownBy(() -> new IdleForTrigger(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdleForTrigger(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdleForTrigger(1441))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void firesWhenIdleThresholdReachedAndResetsOnUserActivity() throws Exception {
        AtomicLong fakeIdleMs = new AtomicLong(0L);
        IdleTimeProvider fakeProvider = fakeIdleMs::get;

        // 10 minutes required (600,000 ms)
        IdleForTrigger trigger = new IdleForTrigger(10, fakeProvider, 50L);
        CopyOnWriteArrayList<Event> received = new CopyOnWriteArrayList<>();
        CountDownLatch firstLatch = new CountDownLatch(1);

        trigger.start(e -> {
            received.add(e);
            firstLatch.countDown();
        });

        // 1. User is active / idle only 2 minutes (120,000 ms)
        fakeIdleMs.set(120_000L);
        Thread.sleep(120);
        assertThat(received).isEmpty();

        // 2. User reaches 10 minutes idle (600_000 ms)
        fakeIdleMs.set(600_000L);
        boolean firedFirst = firstLatch.await(3, TimeUnit.SECONDS);
        assertThat(firedFirst).as("Trigger should fire when 10 min idle threshold reached").isTrue();
        assertThat(received).hasSize(1);

        Event event = received.getFirst();
        assertThat(event.payload()).containsKeys("idleMinutes", "firedAt");
        assertThat(event.payload().get("idleMinutes")).isEqualTo(10L);

        // 3. User remains idle (e.g. 700_000 ms) - must NOT fire again!
        fakeIdleMs.set(700_000L);
        Thread.sleep(150);
        assertThat(received).as("Trigger must not fire again while user remains continuously idle").hasSize(1);

        // 4. User moves mouse / types - idle drops to 5,000 ms
        fakeIdleMs.set(5_000L);
        Thread.sleep(150);

        // 5. User becomes idle again reaching 10 minutes
        CountDownLatch secondLatch = new CountDownLatch(1);
        trigger.stop();
        trigger.start(e -> {
            received.add(e);
            secondLatch.countDown();
        });

        fakeIdleMs.set(600_000L);
        boolean firedSecond = secondLatch.await(3, TimeUnit.SECONDS);
        trigger.stop();

        assertThat(firedSecond).isTrue();
        assertThat(received).hasSize(2);
    }
}

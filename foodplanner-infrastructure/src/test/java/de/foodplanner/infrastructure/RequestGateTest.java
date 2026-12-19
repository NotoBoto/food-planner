package de.foodplanner.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RequestGateTest {

    @Test
    void serializesConfiguredDelayBeforeRequests() throws InterruptedException {
        List<Duration> waits = new ArrayList<>();
        RequestGate gate = new RequestGate(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                waits::add,
                Duration.ofMillis(200));

        gate.awaitPermission();
        gate.awaitPermission();

        assertThat(waits).containsExactly(Duration.ofMillis(200));
    }

    @Test
    void refusesCancelledRequestEvenWhenNoWaitIsNeeded() throws InterruptedException {
        List<Duration> waits = new ArrayList<>();
        RequestGate gate = new RequestGate(
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                waits::add,
                Duration.ZERO);

        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(gate::awaitPermission).isInstanceOf(InterruptedException.class);
            // Wie Object.wait: Das Flag ist danach gelöscht, eine folgende Anfrage geht normal durch.
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
        } finally {
            Thread.interrupted();
        }
        gate.awaitPermission();
        assertThat(waits).isEmpty();
    }
}

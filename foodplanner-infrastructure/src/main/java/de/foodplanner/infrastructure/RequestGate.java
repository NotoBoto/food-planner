package de.foodplanner.infrastructure;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

public final class RequestGate {

    private final Clock clock;
    private final Sleeper sleeper;
    private final Duration delay;
    private Instant nextRequest;

    public RequestGate(Clock clock, Sleeper sleeper, Duration delay) {
        this.clock = clock;
        this.sleeper = sleeper;
        this.delay = delay;
        this.nextRequest = clock.instant();
    }

    /**
     * Setzt die serielle Pause vor jede Anfrage (§6.1). Ein Thread, der auf den Monitor gewartet hat, wird dabei
     * nicht unterbrochen; wurde seine Anfrage inzwischen abgebrochen, darf er das Gate nicht passieren, auch wenn
     * die Pause schon verstrichen ist und er gar nicht schlafen müsste.
     */
    public synchronized void awaitPermission() throws InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("Anfrage wurde vor dem Request-Gate abgebrochen");
        }
        Instant now = clock.instant();
        if (nextRequest.isAfter(now)) {
            sleeper.sleep(Duration.between(now, nextRequest));
        }
        nextRequest = clock.instant().plus(delay);
    }
}

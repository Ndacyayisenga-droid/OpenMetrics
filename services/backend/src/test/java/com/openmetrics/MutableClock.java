package com.openmetrics;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A clock a test sets to any time, for example to load events on several days through the real endpoints. Copies made
 * with {@link #withZone} show the same time and move with it.
 */
public final class MutableClock extends Clock {

    private final AtomicReference<Instant> now;

    private final ZoneId zone;

    /**
     * Creates a clock in UTC.
     *
     * @param now the time it shows until {@link #set} is called
     */
    public MutableClock(final Instant now) {
        this(new AtomicReference<>(Objects.requireNonNull(now, "now must not be null")), ZoneOffset.UTC);
    }

    private MutableClock(final AtomicReference<Instant> now, final ZoneId zone) {
        this.now = now;
        this.zone = zone;
    }

    /**
     * Sets the time, of this clock and of its copies in other zones.
     *
     * @param now the time the clock shows from now on
     */
    public void set(final Instant now) {
        this.now.set(Objects.requireNonNull(now, "now must not be null"));
    }

    @Override
    public Instant instant() {
        return now.get();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(final ZoneId zone) {
        return new MutableClock(now, Objects.requireNonNull(zone, "zone must not be null"));
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof MutableClock clock && clock.now == now && clock.zone.equals(zone);
    }

    @Override
    public int hashCode() {
        return Objects.hash(System.identityHashCode(now), zone);
    }

    @Override
    public String toString() {
        return "MutableClock[now=" + now.get() + ", zone=" + zone + "]";
    }
}

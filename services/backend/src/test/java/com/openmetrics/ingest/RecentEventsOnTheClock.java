package com.openmetrics.ingest;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Runs the retry window of {@link RecentEvents} on the application's {@link Clock}, so a test that moves the clock
 * also moves the window: a retry sent more than {@value RecentEvents#WINDOW_MINUTES} minutes later is stored again.
 * Not a {@code @TestConfiguration}, which component scanning would add to every test's application: add it with
 * {@code @Import}.
 */
public class RecentEventsOnTheClock {

    @Bean
    @Primary
    RecentEvents recentEventsOnTheClock(final MeterRegistry meters, final Clock clock) {
        return new RecentEvents(meters, () -> TimeUnit.MILLISECONDS.toNanos(clock.millis()));
    }
}

package com.openmetrics.privacy.salts;

import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;

/** Creates {@link DailySalts} with a chosen clock and random source, for tests outside its package. */
public final class TestDailySalts {

    private TestDailySalts() {
    }

    /**
     * Creates the salts service.
     *
     * @param jdbc the database
     * @param random where new salts come from
     * @param clock today's date in UTC
     * @return the service
     */
    public static DailySalts of(final JdbcTemplate jdbc, final SecureRandom random, final Clock clock) {
        return new DailySalts(jdbc, random, clock);
    }
}

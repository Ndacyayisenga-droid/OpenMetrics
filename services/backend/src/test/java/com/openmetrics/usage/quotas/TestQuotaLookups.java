package com.openmetrics.usage.quotas;

import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link QuotaLookup}s for tests in other packages: a new one, so no answer is cached, at a fixed time. */
public final class TestQuotaLookups {

    private TestQuotaLookups() {
    }

    /**
     * A lookup at a fixed time, with an empty cache.
     *
     * @param jdbc the database
     * @param now the time
     * @return the lookup
     */
    public static QuotaLookup at(final JdbcTemplate jdbc, final Instant now) {
        return new QuotaLookup(jdbc, Clock.fixed(now, ZoneOffset.UTC), Ticker.systemTicker());
    }
}

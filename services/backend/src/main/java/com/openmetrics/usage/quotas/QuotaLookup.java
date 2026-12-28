package com.openmetrics.usage.quotas;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import com.github.benmanes.caffeine.cache.Ticker;
import java.sql.Date;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Whether an organization's events of an environment are refused, because the organization is at the hard limit of
 * its plan for the current billing period ({@code organization_quotas}). Events of the {@code production} environment
 * count against one allowance, those of every other environment against another.
 *
 * <p>Answers are cached for {@link #CACHE_FOR}, so a refusal starts, and an upgrade lifts it, at most that long after
 * the change; a new billing period lifts it at once, because a refusal ends with its period.
 */
@Service
public class QuotaLookup {

    /** How long an answer is cached. */
    public static final Duration CACHE_FOR = Duration.ofSeconds(30);

    /** The environment whose events count against the production allowance. */
    static final String PRODUCTION = "production";

    private record Key(UUID organizationId, String scope) {
    }

    private final JdbcTemplate jdbc;

    private final Clock clock;

    private final LoadingCache<Key, Optional<LocalDate>> cache;

    @Autowired
    QuotaLookup(final JdbcTemplate jdbc, final Clock clock) {
        this(jdbc, clock, Ticker.systemTicker());
    }

    QuotaLookup(final JdbcTemplate jdbc, final Clock clock, final Ticker ticker) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.cache = Caffeine.newBuilder().expireAfterWrite(CACHE_FOR).maximumSize(100_000)
                .ticker(Objects.requireNonNull(ticker, "ticker must not be null")).build(this::load);
    }

    /**
     * When the refusal of an organization's events of an environment ends, if they are refused.
     *
     * @param organizationId the organization
     * @param environment the environment's name
     * @return the start of the next billing period, or empty if the events are accepted
     * @throws RuntimeException if the state had to be read and could not be (for example {@code DataAccessException})
     */
    public Optional<Instant> refusedUntil(final UUID organizationId, final String environment) {
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        final String scope = PRODUCTION.equals(environment) ? "production" : "non_production";
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        return cache.get(new Key(organizationId, scope)).filter(end -> !end.isBefore(today))
                .map(end -> end.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
    }

    private Optional<LocalDate> load(final Key key) {
        final List<LocalDate> ends = jdbc.query("""
                SELECT period_ends_on FROM organization_quotas
                WHERE organization_id = ? AND scope = ? AND state = 'hard' AND period_ends_on >= ?
                """, (row, number) -> row.getObject(1, LocalDate.class), key.organizationId(), key.scope(),
                Date.valueOf(clock.instant().atZone(ZoneOffset.UTC).toLocalDate()));
        return ends.stream().findFirst();
    }
}

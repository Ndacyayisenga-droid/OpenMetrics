package com.openmetrics.ingest;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The ingest counters of the usage ledger (docs/ARCHITECTURE.md section 11.2, ADR 016): stored, bot, retried,
 * rejected and excluded events per UTC day of {@code received_at}, site and environment, in {@code ingest_daily_counts}, and in
 * the metric {@value #EVENTS_METRIC}. Counts
 * are collected in memory and added to the table every {@value #FLUSH_SECONDS} seconds (and on shutdown); a failed
 * write is kept for the next one. The usage module takes the rejected events from the table and compares the stored
 * events with the events in ClickHouse.
 */
@Component
class IngestCounts {

    static final int FLUSH_SECONDS = 10;

    /** The received events of this instance by outcome (tag {@code outcome}), for the operational alerts. */
    static final String EVENTS_METRIC = "openmetrics.ingest.events";

    private static final Logger LOG = LoggerFactory.getLogger(IngestCounts.class);

    private record Key(UUID siteId, String environment, LocalDate day, UUID organizationId) {
    }

    /**
     * Events of one request or flush.
     *
     * @param stored events written, bots left out
     * @param bots events written and flagged as bots
     * @param retried retries acknowledged without being stored again
     * @param rejected events refused with a reason code
     * @param excluded events dropped because of the site's exclusions, acknowledged but never stored
     */
    record Counts(long stored, long bots, long retried, long rejected, long excluded) {

        /** Nothing counted. */
        static final Counts NONE = new Counts(0, 0, 0, 0, 0);

        /** Counts without excluded events. */
        Counts(final long stored, final long bots, final long retried, final long rejected) {
            this(stored, bots, retried, rejected, 0);
        }

        Counts plus(final Counts other) {
            return new Counts(stored + other.stored, bots + other.bots, retried + other.retried,
                    rejected + other.rejected, excluded + other.excluded);
        }
    }

    private final Map<Key, Counts> pending = new ConcurrentHashMap<>();

    private final JdbcTemplate jdbc;

    private final Counter storedEvents;

    private final Counter botEvents;

    private final Counter retriedEvents;

    private final Counter rejectedEvents;

    private final Counter excludedEvents;

    IngestCounts(final JdbcTemplate jdbc, final MeterRegistry meters) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        Objects.requireNonNull(meters, "meters must not be null");
        this.storedEvents = Counter.builder(EVENTS_METRIC).tag("outcome", "stored").register(meters);
        this.botEvents = Counter.builder(EVENTS_METRIC).tag("outcome", "bot").register(meters);
        this.retriedEvents = Counter.builder(EVENTS_METRIC).tag("outcome", "retried").register(meters);
        this.rejectedEvents = Counter.builder(EVENTS_METRIC).tag("outcome", "rejected").register(meters);
        this.excludedEvents = Counter.builder(EVENTS_METRIC).tag("outcome", "excluded").register(meters);
    }

    /**
     * Counts the outcome of a tracking request.
     *
     * @param source the environment the events were sent to
     * @param receivedAt when the request was received; its UTC day is the day counted
     * @param counts what became of the request's events
     */
    void count(final EventSource source, final Instant receivedAt, final Counts counts) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        Objects.requireNonNull(counts, "counts must not be null");
        if (counts.equals(Counts.NONE)) {
            return;
        }
        storedEvents.increment(counts.stored());
        botEvents.increment(counts.bots());
        retriedEvents.increment(counts.retried());
        rejectedEvents.increment(counts.rejected());
        excludedEvents.increment(counts.excluded());
        pending.merge(new Key(source.siteId(), source.environment(), receivedAt.atZone(ZoneOffset.UTC).toLocalDate(),
                source.organizationId()), counts, Counts::plus);
    }

    /** Adds what was counted since the last flush; on failure it is kept for the next one. */
    @Scheduled(fixedDelay = FLUSH_SECONDS * 1000L)
    @PreDestroy
    void flush() {
        final Map<Key, Counts> flushed = new ConcurrentHashMap<>();
        for (final Key key : List.copyOf(pending.keySet())) {
            final @Nullable Counts counts = pending.remove(key);
            if (counts != null) {
                flushed.put(key, counts);
            }
        }
        if (flushed.isEmpty()) {
            return;
        }
        try {
            jdbc.batchUpdate("""
                    INSERT INTO ingest_daily_counts (site_id, environment, day, organization_id, stored_events,
                        bot_events, retried_events, rejected_events, excluded_events)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (site_id, environment, day) DO UPDATE SET
                        stored_events = ingest_daily_counts.stored_events + EXCLUDED.stored_events,
                        bot_events = ingest_daily_counts.bot_events + EXCLUDED.bot_events,
                        retried_events = ingest_daily_counts.retried_events + EXCLUDED.retried_events,
                        rejected_events = ingest_daily_counts.rejected_events + EXCLUDED.rejected_events,
                        excluded_events = ingest_daily_counts.excluded_events + EXCLUDED.excluded_events
                    """, flushed.entrySet().stream().map(row -> new Object[] {row.getKey().siteId(),
                        row.getKey().environment(), Date.valueOf(row.getKey().day()), row.getKey().organizationId(),
                        row.getValue().stored(), row.getValue().bots(), row.getValue().retried(),
                        row.getValue().rejected(), row.getValue().excluded()}).toList());
        } catch (final DataAccessException exception) {
            flushed.forEach((key, counts) -> pending.merge(key, counts, Counts::plus));
            LOG.warn("The ingest counts could not be written; retrying at the next flush", exception);
        }
    }
}

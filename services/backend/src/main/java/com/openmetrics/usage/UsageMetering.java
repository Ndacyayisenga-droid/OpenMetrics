package com.openmetrics.usage;

import com.openmetrics.ClickHouse;
import com.openmetrics.Jobs;
import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Date;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The usage ledger's metering (docs/ARCHITECTURE.md section 11.2, ADR 016): writes the {@code metered} rows of
 * {@code usage_daily} as the job {@value #JOB} ({@link Jobs}: one instance at a time), every
 * {@code openmetrics.usage.metering-interval}, and reconciles each new row with the ingest counters.
 *
 * <p>A UTC day is metered once it is closed: {@link #GRACE} after its end, so events still being written to
 * ClickHouse are in. Each run meters the last {@value #CATCH_UP_DAYS} closed days, so days missed while the job did
 * not run are caught up. Per day, site and environment, from the events {@code received_at} that day, bots left out:
 * <ul>
 *   <li>billable events: distinct {@code event_id}s, except those also received in the hour before the day (a retry
 *       across midnight, billed on the day before);</li>
 *   <li>duplicate events: the other stored copies, plus the retries ingest acknowledged without storing them;</li>
 *   <li>rejected events: from the ingest counters ({@code ingest_daily_counts}).</li>
 * </ul>
 * A row is written only where one of the counts is not zero. Rows are inserted, never updated: a day, site and
 * environment that has its row keeps it ({@code usage_daily_one_metered_row_idx}), so a re-run never changes a closed
 * day. Corrections are adjustment rows.
 *
 * <p><b>Reconciliation:</b> for each new row, the events ingest counted as stored must match the copies in ClickHouse.
 * A deviation above {@value #DEVIATION_THRESHOLD} (0.5%) is logged as an error (error tracking reports it) and counted
 * in the metric {@value #DEVIATIONS_METRIC}.
 *
 * <p>{@link #closeOpenDays} meters a site's open days on demand, today included, so a deletion cannot remove events
 * before they are in the ledger.
 */
@Component
@OnlyInRoles(Role.WORKER)
public class UsageMetering {

    static final String JOB = "usage-metering";

    /** How long after the end of a UTC day it is metered. */
    static final Duration GRACE = Duration.ofHours(3);

    static final int CATCH_UP_DAYS = 3;

    static final double DEVIATION_THRESHOLD = 0.005;

    /** Ledger rows whose day did not match the ingest counters. */
    static final String DEVIATIONS_METRIC = "openmetrics.usage.reconciliation.deviations";

    private static final Logger LOG = LoggerFactory.getLogger(UsageMetering.class);

    private record Key(UUID siteId, String environment) {
    }

    /** Non-bot copies in ClickHouse, and the billable ones among them. */
    private record Stored(long copies, long billable) {
    }

    /** One row of {@code ingest_daily_counts}. */
    private record Counted(UUID organizationId, long stored, long retried, long rejected) {
    }

    /**
     * The counts of one metered row.
     *
     * @param billable distinct accepted events, bots left out
     * @param duplicates stored copies of billable events and retries acknowledged without storing
     * @param rejected events refused with a reason code
     */
    record Usage(long billable, long duplicates, long rejected) {

        boolean isEmpty() {
            return billable == 0 && duplicates == 0 && rejected == 0;
        }
    }

    private final JdbcTemplate clickHouse;

    private final JdbcTemplate jdbc;

    private final Jobs jobs;

    private final Counter deviations;

    private final Clock clock;

    private final UsagePeriods periods;

    private final Quotas quotas;

    @Autowired
    UsageMetering(@ClickHouse final DataSource clickHouse, final JdbcTemplate jdbc, final Jobs jobs,
            final MeterRegistry meters, final UsagePeriods periods, final Quotas quotas) {
        this(clickHouse, jdbc, jobs, meters, Clock.systemUTC(), periods, quotas);
    }

    UsageMetering(final DataSource clickHouse, final JdbcTemplate jdbc, final Jobs jobs, final MeterRegistry meters,
            final Clock clock, final UsagePeriods periods, final Quotas quotas) {
        this.periods = Objects.requireNonNull(periods, "periods must not be null");
        this.quotas = Objects.requireNonNull(quotas, "quotas must not be null");
        this.clickHouse = new JdbcTemplate(Objects.requireNonNull(clickHouse, "clickHouse must not be null"));
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
        this.jobs = Objects.requireNonNull(jobs, "jobs must not be null");
        this.deviations = Counter.builder(DEVIATIONS_METRIC)
                .register(Objects.requireNonNull(meters, "meters must not be null"));
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "${openmetrics.usage.metering-interval:1h}",
            initialDelayString = "${openmetrics.usage.metering-interval:1h}")
    void run() {
        jobs.run(JOB, Duration.ofHours(1), this::meterClosedDays);
    }

    /** The last UTC day that is closed at the given time. */
    static LocalDate lastClosedDay(final Instant now) {
        return now.minus(GRACE).atZone(ZoneOffset.UTC).toLocalDate().minusDays(1);
    }

    /**
     * Meters the last closed days of every site, then writes the billing periods that include them
     * ({@link UsagePeriods#refresh}) and evaluates the quotas ({@link Quotas#evaluateAll}); {@link #run} calls it
     * under the job's lock.
     */
    void meterClosedDays() {
        final LocalDate last = lastClosedDay(clock.instant());
        meter(last.minusDays(CATCH_UP_DAYS - 1), last, null);
        periods.refresh(last.minusDays(CATCH_UP_DAYS - 1), last);
        quotas.evaluateAll(last);
    }

    /**
     * Writes the ledger rows of a site's days that have none yet, up to and including today, for example before its
     * events are deleted. Events received later on a day closed this way are not billed.
     *
     * @param siteId the site
     */
    public void closeOpenDays(final UUID siteId) {
        Objects.requireNonNull(siteId, "siteId must not be null");
        final LocalDate today = clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        meter(lastClosedDay(clock.instant()).minusDays(CATCH_UP_DAYS - 1), today, siteId);
    }

    private void meter(final LocalDate from, final LocalDate through, final @Nullable UUID siteId) {
        final UUID run = UUID.randomUUID();
        int written = 0;
        for (LocalDate day = from; !day.isAfter(through); day = day.plusDays(1)) {
            written += meterDay(day, siteId, run);
        }
        LOG.info("Usage metering run {} for {} to {}{}: {} ledger rows written", run, from, through,
                siteId == null ? "" : " of site " + siteId, written);
    }

    private int meterDay(final LocalDate day, final @Nullable UUID siteId, final UUID run) {
        final Map<Key, Stored> stored = stored(day, siteId);
        final Map<Key, Counted> counted = counted(day, siteId);
        final Set<Key> keys = new LinkedHashSet<>(stored.keySet());
        keys.addAll(counted.keySet());
        int written = 0;
        for (final Key key : keys) {
            final Stored copies = stored.getOrDefault(key, new Stored(0, 0));
            final @Nullable Counted ingest = counted.get(key);
            final Usage usage = usage(copies, ingest);
            final @Nullable UUID organizationId = ingest != null ? ingest.organizationId() : organizationOf(key.siteId());
            if (usage.isEmpty() || organizationId == null) {
                if (organizationId == null) {
                    LOG.error("Usage of site {} ({}) on {} not metered: its organization is unknown", key.siteId(),
                            key.environment(), day);
                }
                continue;
            }
            if (insert(organizationId, key, day, usage, run)) {
                written++;
                reconcile(key, day, copies.copies(), ingest == null ? 0 : ingest.stored());
            }
        }
        return written;
    }

    private static Usage usage(final Stored copies, final @Nullable Counted ingest) {
        final long retried = ingest == null ? 0 : ingest.retried();
        final long rejected = ingest == null ? 0 : ingest.rejected();
        return new Usage(copies.billable(), copies.copies() - copies.billable() + retried, rejected);
    }

    private Map<Key, Stored> stored(final LocalDate day, final @Nullable UUID siteId) {
        final String site = siteId == null ? "" : siteId.toString();
        final Map<Key, Stored> stored = new LinkedHashMap<>();
        // Local dates are within a day of the UTC day of receipt; they narrow the parts that are read.
        clickHouse.query("""
                SELECT toString(site_id), environment, count(),
                    uniqExactIf(event_id, (site_id, environment, event_id) NOT IN (
                        SELECT site_id, environment, event_id FROM events
                        WHERE local_date BETWEEN toDate(?) - 1 AND toDate(?) AND NOT is_bot
                            AND received_at >= toDateTime64(toDate(?), 3, 'UTC') - INTERVAL 1 HOUR
                            AND received_at < toDateTime64(toDate(?), 3, 'UTC')))
                FROM events
                WHERE local_date BETWEEN toDate(?) - 1 AND toDate(?) + 1 AND NOT is_bot
                    AND received_at >= toDateTime64(toDate(?), 3, 'UTC')
                    AND received_at < toDateTime64(toDate(?), 3, 'UTC') + INTERVAL 1 DAY
                    AND (? = '' OR site_id = toUUIDOrZero(?))
                GROUP BY site_id, environment
                """, row -> {
            stored.put(new Key(UUID.fromString(row.getString(1)), row.getString(2)),
                    new Stored(row.getLong(3), row.getLong(4)));
        }, day.toString(), day.toString(), day.toString(), day.toString(), day.toString(), day.toString(),
                day.toString(), day.toString(), site, site);
        return stored;
    }

    private Map<Key, Counted> counted(final LocalDate day, final @Nullable UUID siteId) {
        final Map<Key, Counted> counted = new LinkedHashMap<>();
        jdbc.query("""
                SELECT site_id, environment, organization_id, stored_events, retried_events, rejected_events
                FROM ingest_daily_counts WHERE day = ? AND (CAST(? AS uuid) IS NULL OR site_id = ?)
                """, row -> {
            counted.put(new Key(row.getObject(1, UUID.class), row.getString(2)), new Counted(
                    row.getObject(3, UUID.class), row.getLong(4), row.getLong(5), row.getLong(6)));
        }, Date.valueOf(day), siteId, siteId);
        return counted;
    }

    private @Nullable UUID organizationOf(final UUID siteId) {
        final List<UUID> organizations =
                jdbc.queryForList("SELECT organization_id FROM sites WHERE id = ?", UUID.class, siteId);
        return organizations.isEmpty() ? null : organizations.getFirst();
    }

    /** Writes a metered row unless the day already has one; returns whether it was written. */
    private boolean insert(final UUID organizationId, final Key key, final LocalDate day, final Usage usage,
            final UUID run) {
        return jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, job_run_id)
                VALUES (?, ?, ?, ?, 'metered', ?, ?, ?, ?)
                ON CONFLICT (site_id, environment, day) WHERE kind = 'metered' DO NOTHING
                """, organizationId, key.siteId(), key.environment(), Date.valueOf(day), usage.billable(),
                usage.duplicates(), usage.rejected(), run) == 1;
    }

    private void reconcile(final Key key, final LocalDate day, final long inClickHouse, final long countedByIngest) {
        if (deviates(inClickHouse, countedByIngest)) {
            deviations.increment();
            LOG.error("Usage of site {} ({}) on {} deviates: ingest stored {} events, ClickHouse holds {}",
                    key.siteId(), key.environment(), day, countedByIngest, inClickHouse);
        }
    }

    /** Whether two counts of the same events differ by more than {@link #DEVIATION_THRESHOLD} of the larger. */
    static boolean deviates(final long expected, final long actual) {
        final long larger = Math.max(expected, actual);
        return larger > 0 && Math.abs(expected - actual) > DEVIATION_THRESHOLD * larger;
    }
}

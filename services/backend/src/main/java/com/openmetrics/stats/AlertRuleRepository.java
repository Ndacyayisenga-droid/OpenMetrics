package com.openmetrics.stats;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads and writes {@code alert_rules}. */
@Repository
class AlertRuleRepository {

    /** The kinds of rule (contracts/openapi.yaml, {@code AlertRuleType}). */
    enum Type {

        /** The metric rose by at least the threshold in percent on the mean of the seven days before. */
        TRAFFIC_SPIKE,

        /** The metric fell by at least the threshold in percent on the mean of the seven days before. */
        TRAFFIC_DROP,

        /** A goal had fewer conversions than the threshold. */
        GOAL_BELOW;

        /** The name in the API and the database. */
        String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Type of(final String apiName) {
            return valueOf(apiName.toUpperCase(Locale.ROOT));
        }
    }

    /**
     * A stored rule.
     *
     * @param id the id
     * @param siteId the site
     * @param type the kind
     * @param metric {@code visitors} or {@code pageviews} for a traffic rule, else null
     * @param goalId the goal of a goal rule, else null
     * @param threshold percent for a traffic rule, conversions for a goal rule
     * @param lastCheckedOn the last local day checked, or null
     * @param createdAt when it was created
     */
    record StoredRule(UUID id, UUID siteId, Type type, @Nullable String metric, @Nullable UUID goalId, int threshold,
            @Nullable LocalDate lastCheckedOn, Instant createdAt) {
    }

    /**
     * A rule due for a check, with what the check needs of its site.
     *
     * @param rule the rule
     * @param organizationId the site's organization
     * @param siteName the site's name
     * @param timezone the site's timezone
     * @param reportingCurrency the site's currency
     * @param retentionMonths the site's retention
     * @param locationPrecision the site's location precision
     */
    record Due(StoredRule rule, UUID organizationId, String siteName, String timezone, String reportingCurrency,
            int retentionMonths, String locationPrecision) {
    }

    private static final String COLUMNS = """
            a.id, a.site_id, a.type, a.metric, a.goal_id, a.threshold, a.last_checked_on, a.created_at
            """;

    private final JdbcTemplate jdbc;

    AlertRuleRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** The rules of a site, oldest first. */
    List<StoredRule> list(final UUID siteId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM alert_rules a WHERE a.site_id = ? ORDER BY a.created_at, a.id",
                AlertRuleRepository::rule, siteId);
    }

    /** Locks the site's rules until the transaction ends, so two requests cannot pass the limit together. */
    void lock(final UUID siteId) {
        jdbc.queryForList("SELECT id FROM sites WHERE id = ? FOR UPDATE", UUID.class, siteId);
    }

    int count(final UUID siteId) {
        return Optional.ofNullable(jdbc.queryForObject("SELECT count(*) FROM alert_rules WHERE site_id = ?",
                Integer.class, siteId)).orElse(0);
    }

    StoredRule create(final UUID siteId, final Type type, final @Nullable String metric, final @Nullable UUID goalId,
            final int threshold, final UUID createdBy) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                INSERT INTO alert_rules (site_id, type, metric, goal_id, threshold, created_by)
                VALUES (?, ?, ?, ?, ?, ?)
                RETURNING id, site_id, type, metric, goal_id, threshold, last_checked_on, created_at
                """, AlertRuleRepository::rule, siteId, type.apiName(), metric, goalId, threshold, createdBy));
    }

    boolean delete(final UUID siteId, final UUID ruleId) {
        return jdbc.update("DELETE FROM alert_rules WHERE site_id = ? AND id = ?", siteId, ruleId) == 1;
    }

    /**
     * Locks the next rule of an active site that is due: its site's local time is past {@code hour} o'clock and the
     * day before has not been checked. Rules locked by another instance are skipped.
     *
     * @param now the current time
     * @param hour the local hour from which a day's check runs
     * @return the rule, or empty if none is due
     */
    Optional<Due> lockNextDue(final Instant now, final int hour) {
        return jdbc.query("SELECT " + COLUMNS + """
                , st.organization_id, st.name AS site_name, st.timezone, st.reporting_currency,
                  st.retention_months, st.location_precision
                FROM alert_rules a
                JOIN sites st ON st.id = a.site_id AND st.status = 'active'
                WHERE extract(hour FROM (?::timestamptz AT TIME ZONE st.timezone)) >= ?
                  AND (a.last_checked_on IS NULL
                       OR a.last_checked_on < (?::timestamptz AT TIME ZONE st.timezone)::date - 1)
                ORDER BY a.last_checked_on NULLS FIRST, a.id
                LIMIT 1
                FOR UPDATE OF a SKIP LOCKED
                """, (row, number) -> new Due(rule(row, number), row.getObject("organization_id", UUID.class),
                row.getString("site_name"), row.getString("timezone"), row.getString("reporting_currency"),
                row.getInt("retention_months"), row.getString("location_precision")), Timestamp.from(now), hour,
                Timestamp.from(now)).stream().findFirst();
    }

    void checked(final UUID ruleId, final LocalDate day) {
        jdbc.update("UPDATE alert_rules SET last_checked_on = ? WHERE id = ?", Date.valueOf(day), ruleId);
    }

    private static StoredRule rule(final ResultSet row, final int number) throws SQLException {
        final @Nullable Date checked = row.getDate("last_checked_on");
        return new StoredRule(row.getObject("id", UUID.class), row.getObject("site_id", UUID.class),
                Type.of(row.getString("type")), row.getString("metric"), row.getObject("goal_id", UUID.class),
                row.getInt("threshold"), checked == null ? null : checked.toLocalDate(),
                row.getTimestamp("created_at").toInstant());
    }
}

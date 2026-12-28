package com.openmetrics.plans;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads {@code plans}, {@code entitlements} and {@code subscriptions}; the only code that does. */
@Repository
class PlanRepository {

    /**
     * One row of {@code subscriptions}.
     *
     * @param planId the plan
     * @param startsOn the first day
     * @param endsOn the first day after it, or null while it is in force
     */
    record Subscription(String planId, LocalDate startsOn, @Nullable LocalDate endsOn) {
    }

    private final JdbcTemplate jdbc;

    PlanRepository(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /** The plan with its entitlements; entitlements of features this version does not know are left out. */
    Optional<Plan> plan(final String id) {
        final List<String> names = jdbc.queryForList("SELECT name FROM plans WHERE id = ?", String.class, id);
        if (names.isEmpty()) {
            return Optional.empty();
        }
        final Map<Feature, Allowance> entitlements = new EnumMap<>(Feature.class);
        jdbc.query("SELECT feature, quantity FROM entitlements WHERE plan_id = ?", row -> {
            final String key = row.getString(1);
            final long quantity = row.getLong(2);
            final boolean unlimited = row.wasNull();
            Arrays.stream(Feature.values()).filter(feature -> feature.key().equals(key)).findFirst()
                    .ifPresent(feature -> entitlements.put(feature,
                            unlimited ? Allowance.UNLIMITED : Allowance.of(quantity)));
        }, id);
        return Optional.of(new Plan(id, names.getFirst(), entitlements));
    }

    /** The id of the plan new organizations get. */
    Optional<String> defaultPlanId() {
        return jdbc.queryForList("SELECT id FROM plans WHERE is_default", String.class).stream().findFirst();
    }

    /** Whether a plan exists. */
    boolean exists(final String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM plans WHERE id = ?)", Boolean.class,
                id));
    }

    /** The organization's current subscription (without an end), locked until the transaction ends. */
    Optional<Subscription> lockCurrent(final UUID organizationId) {
        jdbc.queryForList("SELECT id FROM organizations WHERE id = ? FOR UPDATE", UUID.class, organizationId);
        return jdbc.query("""
                SELECT plan_id, starts_on, ends_on FROM subscriptions
                WHERE organization_id = ? AND ends_on IS NULL
                """, (row, number) -> new Subscription(row.getString(1), row.getObject(2, LocalDate.class), null),
                organizationId).stream().findFirst();
    }

    /** Ends the current subscription on a day (exclusive) and starts another plan on it. */
    void change(final UUID organizationId, final String planId, final LocalDate from) {
        jdbc.update("UPDATE subscriptions SET ends_on = ? WHERE organization_id = ? AND ends_on IS NULL",
                Date.valueOf(from), organizationId);
        jdbc.update("INSERT INTO subscriptions (organization_id, plan_id, starts_on) VALUES (?, ?, ?)", organizationId,
                planId, Date.valueOf(from));
    }

    /** Replaces the plan of the current subscription, which started on that day. */
    void replaceCurrent(final UUID organizationId, final String planId) {
        jdbc.update("UPDATE subscriptions SET plan_id = ? WHERE organization_id = ? AND ends_on IS NULL", planId,
                organizationId);
    }

    /** The organization's subscriptions in force on some day from {@code from} through {@code through}, oldest first. */
    List<Subscription> subscriptions(final UUID organizationId, final LocalDate from, final LocalDate through) {
        return jdbc.query("""
                SELECT plan_id, starts_on, ends_on FROM subscriptions
                WHERE organization_id = ? AND starts_on <= ? AND (ends_on IS NULL OR ends_on > ?)
                ORDER BY starts_on
                """, (row, number) -> new Subscription(row.getString(1), row.getObject(2, LocalDate.class),
                row.getObject(3, LocalDate.class)), organizationId, Date.valueOf(through), Date.valueOf(from));
    }
}

package com.openmetrics.plans;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

/** Plans for tests: a plan with the entitlements a test needs, and an organization's subscriptions to it. */
public final class TestPlans {

    private final JdbcTemplate jdbc;

    /**
     * Plans in a test's database.
     *
     * @param jdbc the database
     */
    public TestPlans(final JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc must not be null");
    }

    /**
     * Creates a plan.
     *
     * @param entitlements the features it includes, by {@link Feature}, with their quantities (null for no limit)
     * @return its id
     */
    public String plan(final Map<Feature, @Nullable Long> entitlements) {
        final String id = "test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
                .toLowerCase(Locale.ROOT);
        jdbc.update("INSERT INTO plans (id, name) VALUES (?, ?)", id, "Test plan " + id);
        entitlements.forEach((feature, quantity) -> jdbc.update(
                "INSERT INTO entitlements (plan_id, feature, quantity) VALUES (?, ?, ?)", id, feature.key(), quantity));
        return id;
    }

    /**
     * Creates a plan with a fixed id unless it exists, for tests whose configuration names the plan.
     *
     * @param id the plan's id
     * @param name its name
     * @param entitlements the features it includes, by {@link Feature}, with their quantities (null for no limit)
     */
    public void ensure(final String id, final String name, final Map<Feature, @Nullable Long> entitlements) {
        if (jdbc.update("INSERT INTO plans (id, name) VALUES (?, ?) ON CONFLICT (id) DO NOTHING", id, name) == 1) {
            entitlements.forEach((feature, quantity) -> jdbc.update(
                    "INSERT INTO entitlements (plan_id, feature, quantity) VALUES (?, ?, ?)", id, feature.key(),
                    quantity));
        }
    }

    /**
     * Replaces the organization's subscriptions with one plan from a day on.
     *
     * @param organizationId the organization
     * @param planId the plan
     * @param from the first day
     */
    public void subscribe(final UUID organizationId, final String planId, final LocalDate from) {
        jdbc.update("DELETE FROM subscriptions WHERE organization_id = ?", organizationId);
        jdbc.update("INSERT INTO subscriptions (organization_id, plan_id, starts_on) VALUES (?, ?, ?)", organizationId,
                planId, Date.valueOf(from));
    }

    /**
     * Ends the organization's subscription in force the day before {@code from} and starts another plan on it.
     *
     * @param organizationId the organization
     * @param planId the new plan
     * @param from its first day
     */
    public void change(final UUID organizationId, final String planId, final LocalDate from) {
        jdbc.update("UPDATE subscriptions SET ends_on = ? WHERE organization_id = ? AND ends_on IS NULL",
                Date.valueOf(from), organizationId);
        jdbc.update("INSERT INTO subscriptions (organization_id, plan_id, starts_on) VALUES (?, ?, ?)", organizationId,
                planId, Date.valueOf(from));
    }

    /**
     * Puts the organization on a new plan with these entitlements from long ago.
     *
     * @param organizationId the organization
     * @param entitlements the plan's entitlements
     * @return the plan's id
     */
    public String onPlan(final UUID organizationId, final Map<Feature, @Nullable Long> entitlements) {
        final String id = plan(entitlements);
        subscribe(organizationId, id, LocalDate.parse("2000-01-01"));
        return id;
    }
}

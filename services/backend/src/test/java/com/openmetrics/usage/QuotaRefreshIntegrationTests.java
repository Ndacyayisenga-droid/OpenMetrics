package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.Subscriptions;
import com.openmetrics.plans.TestPlans;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link QuotaRefresh}: a plan change lifts a refusal at once, without waiting for the next metering run. */
@SpringBootTest
class QuotaRefreshIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Subscriptions subscriptions;

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Refresh tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    @Test
    void shouldLiftTheHardLimitAsSoonAsThePlanChanges() {
        // GIVEN an organization at the hard limit of this period
        final TestPlans plans = new TestPlans(jdbc);
        plans.subscribe(organization, plans.plan(Map.of(Feature.EVENTS, 1_000L)), LocalDate.parse("2026-01-01"));
        final LocalDate today = LocalDate.now(ZoneOffset.UTC);
        final Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO organization_quotas (organization_id, scope, period_starts_on, period_ends_on, state,
                    events, allowance, soft_at, grace_started_at, grace_ends_at, hard_at)
                VALUES (?, 'production', ?, ?, 'hard', 1200, 1000, ?, ?, ?, ?)
                """, organization, Date.valueOf(today.withDayOfMonth(1)),
                Date.valueOf(today.withDayOfMonth(today.lengthOfMonth())),
                Timestamp.from(now.minus(9, ChronoUnit.DAYS)), Timestamp.from(now.minus(8, ChronoUnit.DAYS)),
                Timestamp.from(now.minus(1, ChronoUnit.DAYS)), Timestamp.from(now.minus(1, ChronoUnit.DAYS)));
        final Map<Feature, @Nullable Long> unlimited = new HashMap<>();
        unlimited.put(Feature.EVENTS, null);

        // WHEN the organization moves to a plan without an event limit
        subscriptions.change(organization, plans.plan(unlimited));

        // THEN
        assertThat(jdbc.queryForObject("SELECT state FROM organization_quotas WHERE organization_id = ? "
                + "AND scope = 'production'", String.class, organization)).isEqualTo("normal");
    }
}

package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.AbstractIntegrationTest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/**
 * {@link Subscriptions} on the database: a change ends the subscription in force and starts the plan today, a second
 * change on the same day replaces the first, a change to the plan in force changes nothing, and each change is
 * published as {@link PlanChanged}.
 */
@SpringBootTest
@RecordApplicationEvents
class SubscriptionsIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Subscriptions subscriptions;

    @Autowired
    private Entitlements entitlements;

    @Autowired
    private ApplicationEvents events;

    private TestPlans plans;

    private UUID organization;

    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    @BeforeEach
    void createOrganization() {
        plans = new TestPlans(jdbc);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Subscription tests') "
                + "RETURNING id", UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    private List<List<@Nullable Object>> rows() {
        return jdbc.query("SELECT plan_id, starts_on, ends_on FROM subscriptions WHERE organization_id = ? "
                + "ORDER BY starts_on", (row, number) -> Arrays.<@Nullable Object>asList(row.getString(1),
                row.getObject(2, LocalDate.class), row.getObject(3, LocalDate.class)), organization);
    }

    @Test
    void shouldEndThePlanInForceAndStartTheNewOneToday() {
        // GIVEN an organization on a plan since January
        final String before = plans.plan(Map.of());
        final String after = plans.plan(Map.of(Feature.EVENTS, 1_000L));
        plans.subscribe(organization, before, LocalDate.parse("2026-01-01"));

        // WHEN
        final boolean changed = subscriptions.change(organization, after);

        // THEN
        assertThat(changed).as("changed").isTrue();
        assertThat(rows()).as("subscriptions").containsExactly(
                Arrays.<@Nullable Object>asList(before, LocalDate.parse("2026-01-01"), today),
                Arrays.<@Nullable Object>asList(after, today, null));
        assertThat(entitlements.currentPlan(organization).id()).as("current plan").isEqualTo(after);
        assertThat(events.stream(PlanChanged.class)).extracting(PlanChanged::organizationId, PlanChanged::planId)
                .containsExactly(tuple(organization, after));
    }

    @Test
    void shouldReplaceAChangeOfTheSameDayAndIgnoreAChangeToThePlanInForce() {
        // GIVEN a new organization, on the default plan since today
        final String first = plans.plan(Map.of());
        final String second = plans.plan(Map.of());

        // WHEN
        subscriptions.change(organization, first);
        subscriptions.change(organization, second);
        final boolean again = subscriptions.change(organization, second);

        // THEN
        assertThat(again).as("changed by the change to the plan in force").isFalse();
        assertThat(rows()).as("subscriptions").containsExactly(Arrays.<@Nullable Object>asList(second, today, null));
        assertThat(events.stream(PlanChanged.class).map(PlanChanged::planId)).containsExactly(first, second);
    }

    @Test
    void shouldReturnToTheDefaultPlanAndRefuseAnUnknownPlan() {
        // GIVEN
        plans.onPlan(organization, Map.of());

        // WHEN
        final boolean changed = subscriptions.changeToDefault(organization);

        // THEN
        assertThat(changed).isTrue();
        assertThat(entitlements.currentPlan(organization).id()).isEqualTo("early_access");
        assertThatThrownBy(() -> subscriptions.change(organization, "no_such_plan"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(subscriptions.exists("early_access")).isTrue();
        assertThat(subscriptions.plan("early_access")).map(Plan::name).contains("Early access");
    }
}

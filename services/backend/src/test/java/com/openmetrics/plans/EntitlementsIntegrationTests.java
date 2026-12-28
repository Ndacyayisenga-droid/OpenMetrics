package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.AbstractIntegrationTest;
import java.time.LocalDate;
import java.util.HashMap;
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

/**
 * {@link Entitlements} on the database: the default plan of a new organization, the early-access entitlements, and the
 * plans in force over a range with a gap and a change.
 */
@SpringBootTest
class EntitlementsIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Entitlements entitlements;

    private TestPlans plans;

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        plans = new TestPlans(jdbc);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Plan tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    @Test
    void shouldPutANewOrganizationOnEarlyAccessWithTheLimitsThatAppliedBeforePlans() {
        // WHEN
        final Plan plan = entitlements.currentPlan(organization);

        // THEN
        assertThat(jdbc.queryForList("SELECT plan_id FROM subscriptions WHERE organization_id = ?", String.class,
                organization)).as("subscriptions").containsExactly("early_access");
        assertThat(plan.id()).as("plan").isEqualTo("early_access");
        assertThat(plan.name()).as("name").isEqualTo("Early access");
        assertThat(plan.entitlements()).as("entitlements").isEqualTo(Map.of(
                Feature.EVENTS, Allowance.UNLIMITED,
                Feature.NON_PRODUCTION_EVENTS, Allowance.UNLIMITED,
                Feature.TEAM_MEMBERS, Allowance.of(500),
                Feature.API_KEYS, Allowance.of(50),
                Feature.SHARED_LINKS, Allowance.of(50),
                Feature.REQUIRE_MFA, Allowance.UNLIMITED));
    }

    @Test
    void shouldAnswerFromTheCurrentPlan() {
        // GIVEN: a plan with two API keys and no shared links
        plans.onPlan(organization, Map.of(Feature.API_KEYS, 2L));

        // THEN
        assertThat(entitlements.allowance(organization, Feature.API_KEYS)).as("API keys").isEqualTo(Allowance.of(2));
        assertThat(entitlements.allows(organization, Feature.API_KEYS)).as("allows API keys").isTrue();
        assertThat(entitlements.allows(organization, Feature.SHARED_LINKS)).as("allows shared links").isFalse();
    }

    @Test
    void shouldIgnoreAnEntitlementThisVersionDoesNotKnow() {
        // GIVEN
        final String plan = plans.onPlan(organization, Map.of(Feature.API_KEYS, 2L));
        jdbc.update("INSERT INTO entitlements (plan_id, feature, quantity) VALUES (?, 'teleportation', 1)", plan);

        // THEN
        assertThat(entitlements.currentPlan(organization).entitlements()).as("entitlements")
                .isEqualTo(Map.of(Feature.API_KEYS, Allowance.of(2)));
    }

    @Test
    void shouldCoverEveryDayWithTheDefaultPlanBeforeTheFirstSubscriptionAndEachPlanAfterAChange() {
        // GIVEN: a small plan from March 10, a large one from March 20
        final Map<Feature, @Nullable Long> unlimited = new HashMap<>();
        unlimited.put(Feature.EVENTS, null);
        final String small = plans.plan(Map.of(Feature.EVENTS, 100L));
        final String large = plans.plan(unlimited);
        plans.subscribe(organization, small, LocalDate.parse("2031-03-10"));
        plans.change(organization, large, LocalDate.parse("2031-03-20"));

        // WHEN
        final List<PlanInForce> inForce = entitlements.plansInForce(organization, LocalDate.parse("2031-03-01"),
                LocalDate.parse("2031-03-31"));

        // THEN
        assertThat(inForce).as("plans in force").extracting(entry -> entry.plan().id(), PlanInForce::from,
                PlanInForce::through).containsExactly(
                tuple("early_access", LocalDate.parse("2031-03-01"), LocalDate.parse("2031-03-09")),
                tuple(small, LocalDate.parse("2031-03-10"), LocalDate.parse("2031-03-19")),
                tuple(large, LocalDate.parse("2031-03-20"), LocalDate.parse("2031-03-31")));
    }

    @Test
    void shouldCoverADayInsideOneSubscription() {
        // GIVEN
        final String small = plans.plan(Map.of(Feature.EVENTS, 100L));
        plans.subscribe(organization, small, LocalDate.parse("2031-03-10"));

        // WHEN
        final List<PlanInForce> inForce = entitlements.plansInForce(organization, LocalDate.parse("2031-04-02"),
                LocalDate.parse("2031-04-02"));

        // THEN
        assertThat(inForce).as("plans in force").extracting(entry -> entry.plan().id(), PlanInForce::from,
                PlanInForce::through).containsExactly(
                tuple(small, LocalDate.parse("2031-04-02"), LocalDate.parse("2031-04-02")));
    }
}

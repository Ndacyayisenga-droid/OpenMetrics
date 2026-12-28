package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.notifications.Notifications;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import com.openmetrics.usage.quotas.TestQuotaLookups;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * {@link Quotas} on the database, from the ledger to the refusal: soft limit, grace period and hard limit with an email
 * to the owner at each, the refusal ingest sees, a new period and an upgrade during the grace period lifting it, and
 * production apart from the other environments. The tests use March 2031, a month no other test writes ledger rows
 * for, at fixed times.
 */
@SpringBootTest(properties = {
        // An SMTP server, so emails are queued as jobs; nothing listens there.
        "spring.mail.host=localhost",
        "spring.mail.port=9"})
class QuotasIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UsagePeriods periods;

    @Autowired
    private Notifications notifications;

    @Autowired
    private QuotaProperties properties;

    @Autowired
    private PlatformTransactionManager transactions;

    private TestPlans plans;

    private UUID organization;

    private UUID site;

    private String owner;

    @BeforeEach
    void createOrganization() {
        plans = new TestPlans(jdbc);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Quota tests') RETURNING id",
                UUID.class);
        site = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
        owner = "owner-" + UUID.randomUUID() + "@example.com";
        final UUID user = jdbc.queryForObject("INSERT INTO users (idp_issuer, idp_subject, email) VALUES "
                + "('quota-tests', ?, ?) RETURNING id", UUID.class, owner, owner);
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?, ?, 'owner')", organization,
                user);
        plans.onPlan(organization, Map.of(Feature.EVENTS, 1000L, Feature.NON_PRODUCTION_EVENTS, 100L));
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM jobs WHERE type = 'email' AND payload->>'to' = ?", owner);
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
        jdbc.update("DELETE FROM users WHERE idp_issuer = 'quota-tests'");
    }

    private Quotas quotas(final String now) {
        return new Quotas(jdbc, periods, notifications, properties, transactions,
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }

    private void metered(final String environment, final String day, final long billable) {
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, job_run_id)
                VALUES (?, ?, ?, ?, 'metered', ?, 0, 0, ?)
                """, organization, site, environment, Date.valueOf(day), billable, UUID.randomUUID());
    }

    private String state(final String scope) {
        return jdbc.queryForObject("SELECT state FROM organization_quotas WHERE organization_id = ? AND scope = ?",
                String.class, organization, scope);
    }

    /** The templates of the emails queued for the owner, oldest first. */
    private List<String> emails() {
        return jdbc.queryForList("""
                SELECT payload->>'template' FROM jobs WHERE type = 'email' AND payload->>'to' = ?
                ORDER BY created_at, id
                """, String.class, owner);
    }

    private Optional<Instant> refusedUntil(final String now, final String environment) {
        return TestQuotaLookups.at(jdbc, Instant.parse(now)).refusedUntil(organization, environment);
    }

    @Test
    void shouldWarnThenGiveAGracePeriodThenRefuseAndLiftTheLimitInTheNextPeriod() {
        // GIVEN 850 of 1,000 production events
        metered("production", "2031-03-05", 850);

        // WHEN
        quotas("2031-03-10T12:00:00Z").evaluate(organization);

        // THEN the owner is warned
        assertThat(state("production")).as("state at 85%").isEqualTo("soft");
        assertThat(emails()).as("emails").containsExactly("quota-soft");

        // WHEN it is evaluated again still below the allowance
        metered("production", "2031-03-08", 50);
        quotas("2031-03-10T13:00:00Z").evaluate(organization);

        // THEN the owner is not warned twice
        assertThat(state("production")).as("state at 90%").isEqualTo("soft");
        assertThat(emails()).as("emails after the second evaluation").containsExactly("quota-soft");

        // WHEN the allowance is reached
        metered("production", "2031-03-10", 150);
        quotas("2031-03-11T12:00:00Z").evaluate(organization);

        // THEN the grace period starts, events are still accepted, and the owner is told
        assertThat(state("production")).as("state at the allowance").isEqualTo("grace");
        assertThat(emails()).as("emails").containsExactly("quota-soft", "quota-grace");
        assertThat(jdbc.queryForObject("SELECT grace_ends_at FROM organization_quotas WHERE organization_id = ? "
                + "AND scope = 'production'", Instant.class, organization)).as("grace ends")
                .isEqualTo(Instant.parse("2031-03-18T12:00:00Z"));
        assertThat(refusedUntil("2031-03-11T12:00:00Z", "production")).as("refused in the grace period").isEmpty();

        // WHEN it is evaluated again within the grace period
        quotas("2031-03-15T12:00:00Z").evaluate(organization);

        // THEN nothing changes
        assertThat(state("production")).as("state within the grace period").isEqualTo("grace");
        assertThat(emails()).as("emails").hasSize(2);

        // WHEN the grace period has ended
        quotas("2031-03-19T12:00:00Z").evaluate(organization);

        // THEN production events are refused until April, the other environments' are not, and the owner is told
        assertThat(state("production")).as("state after the grace period").isEqualTo("hard");
        assertThat(emails()).as("emails").containsExactly("quota-soft", "quota-grace", "quota-hard");
        assertThat(refusedUntil("2031-03-19T12:00:00Z", "production")).as("production refused until")
                .contains(Instant.parse("2031-04-01T00:00:00Z"));
        assertThat(refusedUntil("2031-03-19T12:00:00Z", "staging")).as("staging refused").isEmpty();

        // WHEN April starts, before the next evaluation
        // THEN the refusal has ended with its period
        assertThat(refusedUntil("2031-04-01T00:00:01Z", "production")).as("refused in April").isEmpty();

        // WHEN April is evaluated
        quotas("2031-04-02T12:00:00Z").evaluate(organization);

        // THEN the state starts again from normal
        assertThat(state("production")).as("state in April").isEqualTo("normal");
        assertThat(emails()).as("emails").hasSize(3);
    }

    @Test
    void shouldLiftTheLimitWhenThePlanIsUpgradedDuringTheGracePeriod() {
        // GIVEN a grace period
        metered("production", "2031-03-05", 1200);
        quotas("2031-03-10T12:00:00Z").evaluate(organization);
        assertThat(state("production")).as("state before the upgrade").isEqualTo("grace");

        // WHEN the organization moves to a plan with 100,000 events, and the grace period would have ended
        plans.change(organization, plans.plan(Map.of(Feature.EVENTS, 100_000L,
                Feature.NON_PRODUCTION_EVENTS, 100L)), LocalDate.parse("2031-03-11"));
        quotas("2031-03-18T12:00:00Z").evaluate(organization);

        // THEN no event is refused and no further email is sent
        assertThat(state("production")).as("state after the upgrade").isEqualTo("normal");
        assertThat(refusedUntil("2031-03-18T12:00:00Z", "production")).as("refused").isEmpty();
        assertThat(emails()).as("emails").containsExactly("quota-grace");
    }

    @Test
    void shouldCountTheOtherEnvironmentsAgainstTheirOwnAllowance() {
        // GIVEN staging above its allowance, production well below
        metered("staging", "2031-03-05", 150);
        metered("production", "2031-03-05", 100);

        // WHEN
        quotas("2031-03-10T12:00:00Z").evaluate(organization);

        // THEN
        assertThat(state("non_production")).as("other environments").isEqualTo("grace");
        assertThat(state("production")).as("production").isEqualTo("normal");
        assertThat(jdbc.queryForObject("SELECT payload->'variables'->>'scope' FROM jobs WHERE type = 'email' "
                + "AND payload->>'to' = ?", String.class, owner)).as("the email names the allowance")
                .isEqualTo("event allowance for other environments");
    }

    @Test
    void shouldWriteToEachOwnerInTheirLanguage() {
        // GIVEN an owner who reads German, and staging above its allowance
        jdbc.update("UPDATE users SET locale = 'de' WHERE email = ?", owner);
        metered("staging", "2031-03-05", 150);

        // WHEN
        quotas("2031-03-10T12:00:00Z").evaluate(organization);

        // THEN the email and the notification centre are in German
        assertThat(jdbc.queryForObject("SELECT payload->>'language' FROM jobs WHERE type = 'email' "
                + "AND payload->>'to' = ?", String.class, owner)).isEqualTo("de");
        assertThat(jdbc.queryForObject("SELECT payload->'variables'->>'scope' FROM jobs WHERE type = 'email' "
                + "AND payload->>'to' = ?", String.class, owner)).isEqualTo("Kontingent für Ereignisse anderer Umgebungen");
        assertThat(jdbc.queryForObject("SELECT n.title FROM notifications n JOIN users u ON u.id = n.user_id "
                + "WHERE u.email = ?", String.class, owner))
                .isEqualTo("Quota tests hat das Kontingent für Ereignisse anderer Umgebungen erreicht");
    }

    @Test
    void shouldEvaluateEveryOrganizationWithUsageThisPeriod() {
        // GIVEN
        metered("production", "2031-03-05", 900);

        // WHEN the metering job's evaluation runs
        quotas("2031-03-10T12:00:00Z").evaluateAll(LocalDate.parse("2031-03-09"));

        // THEN
        assertThat(state("production")).as("state").isEqualTo("soft");
    }
}

package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link PlanOverrides} on the database: what it refuses, and revoking overrides that began or have not yet. */
@SpringBootTest
class PlanOverridesIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlanOverrides overrides;

    @Autowired
    private Entitlements entitlements;

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Override tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    @Test
    void shouldRefuseWhatIsNotAnOverride() {
        // GIVEN
        final LocalDate endsOn = today().plusDays(3);

        // THEN
        assertThatThrownBy(() -> overrides.grant(organization, null, null, null, endsOn, "r", "s"))
                .as("neither").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> overrides.grant(organization, "early_access", Feature.EVENTS, null, endsOn, "r", "s"))
                .as("both").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> overrides.grant(organization, "no_such_plan", null, null, endsOn, "r", "s"))
                .as("unknown plan").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> overrides.grant(organization, null, Feature.EVENTS, -1L, endsOn, "r", "s"))
                .as("negative").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> overrides.grant(organization, null, Feature.EVENTS, 1L, today(), "r", "s"))
                .as("ends today").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> overrides.grant(organization, null, Feature.EVENTS, 1L,
                today().plusDays(PlanOverrides.MAX_DAYS + 1), "r", "s"))
                .as("too far").isInstanceOf(IllegalArgumentException.class);
        assertThat(overrides.list(organization)).as("overrides").isEmpty();
    }

    @Test
    void shouldGiveUnlimitedEventsUntilRevoked() {
        // GIVEN
        new TestPlans(jdbc).onPlan(organization, Map.of(Feature.EVENTS, 100L));

        // WHEN
        final PlanOverride given = overrides.grant(organization, null, Feature.EVENTS, null, today().plusDays(7),
                "Launch", "grace@staff.test");

        // THEN
        assertThat(given.inForceOn(today())).as("in force").isTrue();
        assertThat(entitlements.allowance(organization, Feature.EVENTS)).as("events").isEqualTo(Allowance.UNLIMITED);

        // WHEN
        final PlanOverride revoked = overrides.revoke(organization, given.id(), "ada@staff.test").orElseThrow();

        // THEN
        assertThat(revoked.endsOn()).as("ends today").isEqualTo(today());
        assertThat(revoked.revokedBy()).as("revoked by").isEqualTo("ada@staff.test");
        assertThat(entitlements.allowance(organization, Feature.EVENTS)).as("events").isEqualTo(Allowance.of(100));
        assertThat(overrides.revoke(UUID.randomUUID(), given.id(), "x")).as("of another organization").isEmpty();
    }

    @Test
    void shouldRevokeAnOverrideThatHasNotBegunOnItsFirstDay() {
        // GIVEN: an override from next week
        final LocalDate from = today().plusDays(7);
        final UUID id = jdbc.queryForObject("""
                INSERT INTO plan_overrides (organization_id, feature, quantity, starts_on, ends_on, reason, created_by)
                VALUES (?, 'events', 5, ?, ?, 'Later', 'grace@staff.test') RETURNING id
                """, UUID.class, organization, Date.valueOf(from), Date.valueOf(from.plusDays(7)));

        // WHEN
        final PlanOverride revoked = overrides.revoke(organization, id, "ada@staff.test").orElseThrow();

        // THEN: an empty range, never in force
        assertThat(revoked.startsOn()).as("starts on").isEqualTo(from);
        assertThat(revoked.endsOn()).as("ends on").isEqualTo(from);
        assertThat(revoked.inForceOn(from)).as("in force on its first day").isFalse();
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }
}

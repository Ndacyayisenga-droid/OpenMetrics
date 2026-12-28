package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container;
import org.testcontainers.utility.MountableFile;

/**
 * The launch plans of V53 and the runbooks that start paid plans and end early access (ADR 022). The runbooks run
 * with psql inside a transaction that is rolled back, so the shared test database keeps early access as its default.
 */
@SpringBootTest
class LaunchPlansIntegrationTests extends AbstractIntegrationTest {

    /** The runbooks in the repository; the tests run in services/backend. */
    private static final Path RUNBOOKS = Path.of("..", "..", "db", "runbooks");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Subscriptions subscriptions;

    private final List<UUID> organizations = new ArrayList<>();

    @AfterEach
    void deleteOrganizations() {
        organizations.forEach(id -> jdbc.update("DELETE FROM organizations WHERE id = ?", id));
    }

    @Nested
    class Plans {

        @Test
        void shouldOfferFreeStarterTeamAndBusinessWithGrowingAllowances() {
            // WHEN
            final Plan free = subscriptions.plan("free").orElseThrow();
            final Plan starter = subscriptions.plan("starter").orElseThrow();
            final Plan team = subscriptions.plan("team").orElseThrow();
            final Plan business = subscriptions.plan("business").orElseThrow();

            // THEN
            assertThat(List.of(free.name(), starter.name(), team.name(), business.name())).as("names")
                    .containsExactly("Free", "Starter", "Team", "Business");
            assertThat(List.of(events(free), events(starter), events(team), events(business))).as("events")
                    .containsExactly(Optional.of(10_000L), Optional.of(100_000L), Optional.of(1_000_000L),
                            Optional.of(5_000_000L));
            for (final Plan plan : List.of(free, starter, team, business)) {
                assertThat(Optional.ofNullable(plan.allowance(Feature.NON_PRODUCTION_EVENTS).quantity()))
                        .as("other environments of " + plan.id() + " get a tenth")
                        .isEqualTo(events(plan).map(events -> events / 10));
            }
            assertThat(free.allowance(Feature.REQUIRE_MFA).included()).as("free requires MFA").isFalse();
            assertThat(starter.allowance(Feature.REQUIRE_MFA).included()).as("starter requires MFA").isFalse();
            assertThat(team.allowance(Feature.REQUIRE_MFA).included()).as("team requires MFA").isTrue();
            assertThat(business.allowance(Feature.TEAM_MEMBERS)).as("business members").isEqualTo(Allowance.UNLIMITED);
        }

        @Test
        void shouldKeepEarlyAccessAsTheDefaultUntilPaidPlansStart() {
            assertThat(subscriptions.defaultPlanId()).as("default plan").contains("early_access");
        }

        private static Optional<Long> events(final Plan plan) {
            return Optional.ofNullable(plan.allowance(Feature.EVENTS).quantity());
        }
    }

    @Nested
    class Runbooks {

        @Test
        void shouldMakeFreeTheDefaultAndMoveEarlyAccessButNotPaidOrganizations() throws Exception {
            // GIVEN: one organization on early access for a year, one since today, one on a paid plan
            final LocalDate today = LocalDate.now(ZoneOffset.UTC);
            final UUID longTime = organization();
            new TestPlans(jdbc).subscribe(longTime, "early_access", today.minusYears(1));
            final UUID newcomer = organization();
            new TestPlans(jdbc).subscribe(newcomer, "early_access", today);
            final UUID paying = organization();
            new TestPlans(jdbc).subscribe(paying, "team", today.minusMonths(1));

            // WHEN
            final List<String> rows = psql(List.of("start-paid-plans.sql", "end-early-access.sql"), """
                    SELECT o, s.plan_id, s.starts_on = (now() AT TIME ZONE 'UTC')::date, s.ends_on IS NULL
                    FROM subscriptions s
                    JOIN (VALUES ('long', '%s'::uuid), ('new', '%s'::uuid), ('paying', '%s'::uuid)) AS v (o, id)
                        ON v.id = s.organization_id
                    ORDER BY o, s.starts_on;
                    INSERT INTO organizations (name) VALUES ('Launch newcomer created by the runbook test');
                    SELECT 'created', s.plan_id FROM subscriptions s JOIN organizations o ON o.id = s.organization_id
                    WHERE o.name = 'Launch newcomer created by the runbook test';
                    """.formatted(longTime, newcomer, paying));

            // THEN
            assertThat(rows).as("psql output").containsExactly(
                    "default plan|free",
                    "moved to free|2",
                    "long|early_access|f|f",
                    "long|free|t|t",
                    "new|free|t|t",
                    "paying|team|f|t",
                    "created|free");
            assertThat(subscriptions.defaultPlanId()).as("default after the rollback").contains("early_access");
        }

        @Test
        void shouldRefuseToEndEarlyAccessBeforePaidPlansStart() throws Exception {
            // GIVEN
            final UUID organization = organization();

            // WHEN
            final Container.ExecResult result = exec(List.of("end-early-access.sql"), "SELECT 1;");

            // THEN
            assertThat(result.getExitCode()).as("psql exit code").isNotZero();
            assertThat(result.getStderr()).as("stderr").contains("run db/runbooks/start-paid-plans.sql first");
            assertThat(jdbc.queryForObject(
                    "SELECT plan_id FROM subscriptions WHERE organization_id = ? AND ends_on IS NULL", String.class,
                    organization)).as("plan").isEqualTo("early_access");
        }
    }

    private UUID organization() {
        final UUID id = jdbc.queryForObject("INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class,
                "Launch " + UUID.randomUUID());
        organizations.add(id);
        return id;
    }

    /** Runs the runbooks and then the checks in one transaction that is rolled back; answers psql's lines. */
    private static List<String> psql(final List<String> runbooks, final String checks) throws Exception {
        final Container.ExecResult result = exec(runbooks, checks);
        assertThat(result.getExitCode()).as("psql exit code, stderr: " + result.getStderr()).isZero();
        return List.of(result.getStdout().strip().split("\n"));
    }

    private static Container.ExecResult exec(final List<String> runbooks, final String checks) throws Exception {
        final List<String> command = new ArrayList<>(List.of("psql", "-U", POSTGRES.getUsername(), "-d",
                POSTGRES.getDatabaseName(), "-X", "-q", "-A", "-t", "-v", "ON_ERROR_STOP=1", "-c", "BEGIN"));
        for (final String runbook : runbooks) {
            final String target = "/tmp/" + runbook;
            POSTGRES.copyFileToContainer(MountableFile.forHostPath(RUNBOOKS.resolve(runbook)), target);
            command.addAll(List.of("-f", target));
        }
        command.addAll(List.of("-c", checks, "-c", "ROLLBACK"));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}

package com.openmetrics.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.plans.TestPlans;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container;
import org.testcontainers.utility.MountableFile;

/**
 * The conversion query of db/runbooks/conversion-measures.sql (docs/validation/phase-5.md), run with psql as the
 * runbook says, over organizations whose early access started in a window no other test uses.
 */
@SpringBootTest
class ConversionMeasuresIntegrationTests extends AbstractIntegrationTest {

    /** The runbook in the repository; the tests run in services/backend. */
    private static final Path RUNBOOK = Path.of("..", "..", "db", "runbooks", "conversion-measures.sql");

    private static final String QUERY = "/tmp/conversion-measures.sql";

    @Autowired
    private JdbcTemplate jdbc;

    private final List<UUID> organizations = new ArrayList<>();

    private @Nullable String plan;

    @AfterEach
    void deleteOrganizations() {
        organizations.forEach(id -> jdbc.update("DELETE FROM organizations WHERE id = ?", id));
        if (plan != null) {
            jdbc.update("DELETE FROM plans WHERE id = ?", plan);
        }
    }

    @Test
    void shouldCountCheckoutsTrialsPaymentsAndPlanChangesOfTheCohort() throws Exception {
        // GIVEN: four organizations started early access in January 2031, one in March
        final TestPlans plans = new TestPlans(jdbc);
        plan = plans.plan(Map.of());
        final UUID waiting = organization(LocalDate.parse("2031-01-03"));
        final UUID trialing = organization(LocalDate.parse("2031-01-05"));
        customer(trialing, false);
        subscription(trialing, "trialing", true);
        final UUID paying = organization(LocalDate.parse("2031-01-05"));
        customer(paying, true);
        subscription(paying, "active", true);
        plans.change(paying, plan, LocalDate.parse("2031-01-15"));
        final UUID cancelled = organization(LocalDate.parse("2031-01-05"));
        customer(cancelled, true);
        subscription(cancelled, "canceled", false);
        plans.change(cancelled, plan, LocalDate.parse("2031-01-25"));
        final UUID later = organization(LocalDate.parse("2031-03-01"));
        customer(later, true);
        subscription(later, "active", false);

        // WHEN
        final Map<String, String> measures = measures("2031-01-01", "2031-02-01");

        // THEN
        assertThat(waiting).as("an organization without checkout").isNotNull();
        assertThat(measures).as("measures").containsExactly(
                Map.entry("Organizations that started early access", "4|4"),
                Map.entry("Started checkout", "3|4"),
                Map.entry("Started a trial", "3|4"),
                Map.entry("Paying now", "1|4"),
                Map.entry("Conversion rate (paying now)", "25.0 %|4"),
                Map.entry("Moved to another plan", "2|4"),
                Map.entry("Time to another plan, median (days)", "15|2"),
                Map.entry("Cancelled", "1|4"));
    }

    @Test
    void shouldAnswerDashesForAnEmptyCohort() throws Exception {
        // WHEN
        final Map<String, String> measures = measures("2032-01-01", "2032-02-01");

        // THEN
        assertThat(measures.get("Organizations that started early access")).as("cohort").isEqualTo("0|0");
        assertThat(measures.get("Conversion rate (paying now)")).as("rate").isEqualTo("–|0");
        assertThat(measures.get("Time to another plan, median (days)")).as("median").isEqualTo("–|0");
    }

    private UUID organization(final LocalDate earlyAccessOn) {
        final UUID id = jdbc.queryForObject("INSERT INTO organizations (name) VALUES (?) RETURNING id", UUID.class,
                "Conversion " + UUID.randomUUID());
        organizations.add(id);
        new TestPlans(jdbc).subscribe(id, "early_access", earlyAccessOn);
        return id;
    }

    private void customer(final UUID organization, final boolean trialUsed) {
        jdbc.update("INSERT INTO billing_customers (organization_id, stripe_customer_id, trial_used) VALUES (?, ?, ?)",
                organization, "cus_" + UUID.randomUUID(), trialUsed);
    }

    private void subscription(final UUID organization, final String status, final boolean trial) {
        jdbc.update("""
                INSERT INTO billing_subscriptions (organization_id, stripe_subscription_id, status, trial_ends_at)
                VALUES (?, ?, ?, CASE WHEN ? THEN now() END)
                """, organization, "sub_" + UUID.randomUUID(), status, trial);
    }

    /** Runs the runbook with psql, as docs/validation/phase-5.md says, and reads "measure → value|count". */
    private static Map<String, String> measures(final String from, final String to) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(RUNBOOK), QUERY);
        final Container.ExecResult result = POSTGRES.execInContainer("psql", "-U", POSTGRES.getUsername(), "-d",
                POSTGRES.getDatabaseName(), "-X", "-A", "-t", "-F", "|", "-v", "from=" + from, "-v", "to=" + to,
                "-f", QUERY);
        assertThat(result.getExitCode()).as("psql exit code, stderr: " + result.getStderr()).isZero();
        final Map<String, String> measures = new LinkedHashMap<>();
        for (final String line : result.getStdout().strip().split("\n")) {
            final String[] columns = line.split("\\|", 2);
            measures.put(columns[0], columns[1]);
        }
        return measures;
    }
}

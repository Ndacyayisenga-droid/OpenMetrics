package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.plans.Feature;
import com.openmetrics.plans.TestPlans;
import java.sql.Date;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * From the ledger to billing periods ({@link UsagePeriods}): only billable events count, production and the other
 * environments apart; deleted sites and adjustments count; events count in the period in which they were received;
 * each plan in force counts for its share of the days; and a period is closed once its last day is metered.
 *
 * <p>The tests use March 2031, a month no other test writes ledger rows for.
 */
@SpringBootTest
class UsagePeriodsIntegrationTests extends AbstractIntegrationTest {

    private static final LocalDate MARCH = LocalDate.parse("2031-03-01");

    private static final LocalDate END = LocalDate.parse("2031-03-31");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UsagePeriods periods;

    private TestPlans plans;

    private UUID organization;

    private UUID site;

    @BeforeEach
    void createSite() {
        plans = new TestPlans(jdbc);
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Period tests') RETURNING id",
                UUID.class);
        site = jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', 'UTC') "
                + "RETURNING id", UUID.class, organization);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    private void metered(final UUID siteId, final String environment, final String day, final long billable,
            final long duplicates, final long rejected) {
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, job_run_id)
                VALUES (?, ?, ?, ?, 'metered', ?, ?, ?, ?)
                """, organization, siteId, environment, Date.valueOf(day), billable, duplicates, rejected,
                UUID.randomUUID());
    }

    private void adjusted(final String day, final long billable) {
        jdbc.update("""
                INSERT INTO usage_daily (organization_id, site_id, environment, day, kind, billable_events,
                    duplicate_events, rejected_events, reason)
                VALUES (?, ?, 'production', ?, 'adjustment', ?, 0, 0, 'Correction')
                """, organization, site, Date.valueOf(day), billable);
    }

    @Test
    void shouldCountOnlyBillableEventsWithProductionApart() {
        // GIVEN: duplicates and rejected events beside the billable ones, in production and in staging
        metered(site, "production", "2031-03-01", 100, 7, 9);
        metered(site, "staging", "2031-03-02", 50, 3, 4);
        metered(site, "preview", "2031-03-03", 5, 0, 0);

        // WHEN
        final UsagePeriods.Period period = periods.period(organization, MARCH, LocalDate.parse("2031-04-02"));

        // THEN
        assertThat(period.production()).as("production events").isEqualTo(100);
        assertThat(period.nonProduction()).as("events in the other environments").isEqualTo(55);
        assertThat(period.startsOn()).as("start").isEqualTo(MARCH);
        assertThat(period.endsOn()).as("end").isEqualTo(END);
        assertThat(period.completeThrough()).as("complete through").isEqualTo(END);
    }

    @Test
    void shouldKeepTheEventsOfADeletedSiteAndIncludeAdjustments() {
        // GIVEN: events of a site that was deleted afterwards (the ledger keeps them), and a correction
        metered(site, "production", "2031-03-04", 40, 0, 0);
        metered(UUID.randomUUID(), "production", "2031-03-05", 25, 0, 0);
        adjusted("2031-03-05", -5);

        // WHEN
        final UsagePeriods.Period period = periods.period(organization, MARCH, LocalDate.parse("2031-04-02"));

        // THEN
        assertThat(period.production()).as("production events").isEqualTo(60);
    }

    @Test
    void shouldCountLateEventsInThePeriodInWhichTheyWereReceived() {
        // GIVEN: the ledger counts by the day an event was received; events about March received on April 1
        metered(site, "production", "2031-02-28", 1000, 0, 0);
        metered(site, "production", "2031-03-31", 10, 0, 0);
        metered(site, "production", "2031-04-01", 300, 0, 0);

        // WHEN
        final UsagePeriods.Period march = periods.period(organization, MARCH, LocalDate.parse("2031-04-02"));
        final UsagePeriods.Period april = periods.period(organization, LocalDate.parse("2031-04-15"),
                LocalDate.parse("2031-04-02"));

        // THEN
        assertThat(march.production()).as("March").isEqualTo(10);
        assertThat(april.production()).as("April").isEqualTo(300);
        assertThat(april.completeThrough()).as("April complete through").isEqualTo(LocalDate.parse("2031-04-02"));
    }

    @Test
    void shouldCountOnlyClosedDaysAndForecastFromTheirAverage() {
        // GIVEN: ten closed days, and a day a deletion closed early
        for (int day = 1; day <= 10; day++) {
            metered(site, "production", "2031-03-%02d".formatted(day), 100, 0, 0);
        }
        metered(site, "production", "2031-03-11", 5000, 0, 0);

        // WHEN
        final UsagePeriods.Period period = periods.period(organization, MARCH, LocalDate.parse("2031-03-10"));

        // THEN
        assertThat(period.production()).as("production events").isEqualTo(1000);
        assertThat(period.completeThrough()).as("complete through").isEqualTo(LocalDate.parse("2031-03-10"));
        assertThat(period.productionForecast()).as("forecast: 100 a day for 31 days").isEqualTo(3100);
    }

    @Test
    void shouldHaveNoForecastBeforeTheFirstDayIsClosed() {
        // WHEN
        final UsagePeriods.Period period = periods.period(organization, MARCH, LocalDate.parse("2031-02-28"));

        // THEN
        assertThat(period.completeThrough()).as("complete through").isNull();
        assertThat(period.production()).as("production events").isZero();
        assertThat(period.productionForecast()).as("forecast").isNull();
    }

    @Test
    void shouldGiveEachPlanItsShareOfTheDaysAfterAPlanChangeMidPeriod() {
        // GIVEN: a small plan for March 1 to 15, a large one from March 16 without a limit for other environments
        final Map<Feature, @Nullable Long> large = new HashMap<>();
        large.put(Feature.EVENTS, 6200L);
        large.put(Feature.NON_PRODUCTION_EVENTS, null);
        final String small = plans.plan(Map.of(Feature.EVENTS, 3100L, Feature.NON_PRODUCTION_EVENTS, 310L));
        final String bigger = plans.plan(large);
        plans.subscribe(organization, small, LocalDate.parse("2031-01-01"));
        plans.change(organization, bigger, LocalDate.parse("2031-03-16"));
        metered(site, "production", "2031-03-10", 1000, 0, 0);
        metered(site, "production", "2031-03-20", 2000, 0, 0);

        // WHEN
        final UsagePeriods.Period period = periods.period(organization, LocalDate.parse("2031-03-20"),
                LocalDate.parse("2031-04-02"));

        // THEN: (3100 × 15 + 6200 × 16) / 31 = 4700; every day's events count against it
        assertThat(period.productionAllowance()).as("production allowance").isEqualTo(4700);
        assertThat(period.nonProductionAllowance()).as("no limit in the other environments").isNull();
        assertThat(period.production()).as("production events").isEqualTo(3000);
        assertThat(period.plan().id()).as("the plan on the day asked for").isEqualTo(bigger);
    }

    @Test
    void shouldAllowNoneOfAFeatureThePlanDoesNotInclude() {
        // GIVEN: a plan with production events only
        plans.onPlan(organization, Map.of(Feature.EVENTS, 1000L));

        // WHEN
        final UsagePeriods.Period period = periods.period(organization, MARCH, LocalDate.parse("2031-04-02"));

        // THEN
        assertThat(period.productionAllowance()).as("production allowance").isEqualTo(1000);
        assertThat(period.nonProductionAllowance()).as("other environments").isZero();
    }

    @Test
    void shouldWriteAnOpenPeriodAndCloseItOnceItsLastDayIsMetered() {
        // GIVEN
        metered(site, "production", "2031-03-30", 70, 0, 0);

        // WHEN the job has metered through March 30
        periods.refresh(LocalDate.parse("2031-03-28"), LocalDate.parse("2031-03-30"));

        // THEN the period is written, open
        assertThat(row()).as("open period").containsEntry("production_events", 70L)
                .containsEntry("complete_through", Date.valueOf("2031-03-30")).containsEntry("closed", false)
                .containsEntry("plan_id", "early_access");

        // WHEN March 31 is metered
        metered(site, "production", "2031-03-31", 30, 0, 0);
        periods.refresh(LocalDate.parse("2031-03-29"), END);

        // THEN it is closed with every day
        assertThat(row()).as("closed period").containsEntry("production_events", 100L)
                .containsEntry("complete_through", Date.valueOf("2031-03-31")).containsEntry("closed", true);

        // WHEN a later run sees a correction to one of its days
        adjusted("2031-03-31", -10);
        metered(site, "production", "2031-04-01", 5, 0, 0);
        periods.refresh(LocalDate.parse("2031-03-30"), LocalDate.parse("2031-04-01"));

        // THEN the closed period does not change, and April is opened
        assertThat(row()).as("closed period after the correction").containsEntry("production_events", 100L);
        assertThat(jdbc.queryForList("""
                SELECT starts_on FROM usage_periods WHERE organization_id = ? ORDER BY starts_on
                """, Date.class, organization)).as("periods")
                .containsExactly(Date.valueOf(MARCH), Date.valueOf("2031-04-01"));
        assertThatThrownBy(() -> jdbc.update("UPDATE usage_periods SET production_events = 0 "
                + "WHERE organization_id = ? AND starts_on = ?", organization, Date.valueOf(MARCH)))
                .as("changing a closed period").isInstanceOf(DataAccessException.class)
                .hasMessageContaining("closed usage periods are immutable");
    }

    @Test
    void shouldWriteNoPeriodForAnOrganizationWithoutUsage() {
        // WHEN
        periods.refresh(LocalDate.parse("2031-03-28"), LocalDate.parse("2031-03-30"));

        // THEN
        assertThat(jdbc.queryForList("SELECT id FROM usage_periods WHERE organization_id = ?", UUID.class,
                organization)).as("periods").isEmpty();
    }

    private Map<String, Object> row() {
        final List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT production_events, complete_through, plan_id, closed_at IS NOT NULL AS closed
                FROM usage_periods WHERE organization_id = ? AND starts_on = ?
                """, organization, Date.valueOf(MARCH));
        assertThat(rows).as("rows of the period").hasSize(1);
        return rows.getFirst();
    }
}

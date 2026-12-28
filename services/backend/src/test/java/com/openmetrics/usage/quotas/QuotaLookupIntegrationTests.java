package com.openmetrics.usage.quotas;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link QuotaLookup}: a hard state refuses its scope's events until its period ends, cached briefly. */
@SpringBootTest
class QuotaLookupIntegrationTests extends AbstractIntegrationTest {

    private static final Instant NOW = Instant.parse("2031-03-20T12:00:00Z");

    @Autowired
    private JdbcTemplate jdbc;

    private UUID organization;

    @BeforeEach
    void createOrganization() {
        organization = jdbc.queryForObject("INSERT INTO organizations (name) VALUES ('Lookup tests') RETURNING id",
                UUID.class);
    }

    @AfterEach
    void deleteOrganization() {
        jdbc.update("DELETE FROM organizations WHERE id = ?", organization);
    }

    private void quota(final String scope, final String state) {
        final boolean over = state.equals("grace") || state.equals("hard");
        jdbc.update("""
                INSERT INTO organization_quotas (organization_id, scope, period_starts_on, period_ends_on, state, events,
                    allowance, grace_started_at, grace_ends_at, hard_at)
                VALUES (?, ?, ?, ?, ?, 1200, 1000, ?, ?, ?)
                ON CONFLICT (organization_id, scope) DO UPDATE SET state = excluded.state,
                    grace_started_at = excluded.grace_started_at, grace_ends_at = excluded.grace_ends_at,
                    hard_at = excluded.hard_at
                """, organization, scope, Date.valueOf("2031-03-01"), Date.valueOf("2031-03-31"), state,
                over ? Timestamp.from(NOW.minus(Duration.ofDays(8))) : null,
                over ? Timestamp.from(NOW.minus(Duration.ofDays(1))) : null,
                state.equals("hard") ? Timestamp.from(NOW.minus(Duration.ofDays(1))) : null);
    }

    @Test
    void shouldRefuseOnlyTheScopeAtTheHardLimitUntilThePeriodEnds() {
        // GIVEN
        quota("production", "hard");
        quota("non_production", "grace");

        // WHEN
        final QuotaLookup lookup = TestQuotaLookups.at(jdbc, NOW);

        // THEN
        assertThat(lookup.refusedUntil(organization, "production")).as("production")
                .contains(Instant.parse("2031-04-01T00:00:00Z"));
        assertThat(lookup.refusedUntil(organization, "staging")).as("other environments in the grace period")
                .isEmpty();
        assertThat(lookup.refusedUntil(UUID.randomUUID(), "production")).as("another organization").isEmpty();
        assertThat(TestQuotaLookups.at(jdbc, Instant.parse("2031-04-01T00:00:00Z"))
                .refusedUntil(organization, "production")).as("in the next period").isEmpty();
    }

    @Test
    void shouldNotRefuseWithAHardStateOfAnEarlierPeriod() {
        // GIVEN a hard state of February that no evaluation of March has replaced yet
        quota("production", "hard");
        jdbc.update("UPDATE organization_quotas SET period_starts_on = ?, period_ends_on = ? WHERE organization_id = ?",
                Date.valueOf("2031-02-01"), Date.valueOf("2031-02-28"), organization);

        // WHEN
        final QuotaLookup lookup = TestQuotaLookups.at(jdbc, NOW);

        // THEN
        assertThat(lookup.refusedUntil(organization, "production")).isEmpty();
    }

    @Test
    void shouldFollowAChangeOnceTheCachedAnswerExpires() {
        // GIVEN an answer cached while the organization was refused
        quota("production", "hard");
        final AtomicLong nanos = new AtomicLong();
        final QuotaLookup lookup = new QuotaLookup(jdbc, Clock.fixed(NOW, ZoneOffset.UTC), nanos::get);
        assertThat(lookup.refusedUntil(organization, "production")).as("before the upgrade").isPresent();

        // WHEN the limit is lifted
        quota("production", "normal");

        // THEN the cached answer holds for its lifetime, then the lift shows
        nanos.addAndGet(QuotaLookup.CACHE_FOR.minusSeconds(1).toNanos());
        assertThat(lookup.refusedUntil(organization, "production")).as("cached").isPresent();
        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(lookup.refusedUntil(organization, "production")).as("after the cache expired").isEmpty();
    }
}

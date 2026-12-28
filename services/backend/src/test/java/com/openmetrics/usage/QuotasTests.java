package com.openmetrics.usage;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.mail.EmailTemplate;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/** {@link Quotas#next}: every transition of a quota state, with the email it sends. */
class QuotasTests {

    private static final QuotaProperties POLICY = new QuotaProperties(URI.create("https://app.example.com"), 0.8,
            Duration.ofDays(7));

    private static final LocalDate PERIOD = LocalDate.parse("2026-12-01");

    private static final Instant NOW = Instant.parse("2026-12-20T04:00:00Z");

    private static final Instant SOFT_AT = Instant.parse("2026-12-15T04:00:00Z");

    private static final Instant GRACE_AT = Instant.parse("2026-12-18T04:00:00Z");

    private static Quotas.Next next(final Quotas.@Nullable Stored current, final long events,
            final @Nullable Long allowance) {
        return Quotas.next(current, events, allowance, NOW, POLICY);
    }

    private static Quotas.Stored stored(final Quotas.State state) {
        return switch (state) {
            case NORMAL -> new Quotas.Stored(PERIOD, state, null, null, null, null);
            case SOFT -> new Quotas.Stored(PERIOD, state, SOFT_AT, null, null, null);
            case GRACE -> new Quotas.Stored(PERIOD, state, SOFT_AT, GRACE_AT, GRACE_AT.plus(Duration.ofDays(7)), null);
            case HARD -> new Quotas.Stored(PERIOD, state, SOFT_AT, Instant.parse("2026-12-10T04:00:00Z"),
                    Instant.parse("2026-12-17T04:00:00Z"), Instant.parse("2026-12-17T05:00:00Z"));
        };
    }

    @Nested
    class FromNormal {

        @Test
        void shouldStayNormalBelowTheSoftLimit() {
            // WHEN
            final Quotas.Next next = next(stored(Quotas.State.NORMAL), 799, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.NORMAL);
            assertThat(next.email()).as("email").isNull();
        }

        @Test
        void shouldWarnAtTheSoftLimit() {
            // WHEN
            final Quotas.Next next = next(stored(Quotas.State.NORMAL), 800, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.SOFT);
            assertThat(next.softAt()).as("soft since").isEqualTo(NOW);
            assertThat(next.email()).as("email").isEqualTo(EmailTemplate.QUOTA_SOFT);
        }

        @Test
        void shouldStartTheGracePeriodAtTheAllowanceEvenWithoutASoftStateFirst() {
            // WHEN
            final Quotas.Next next = next(null, 1000, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.GRACE);
            assertThat(next.graceStartedAt()).as("grace started").isEqualTo(NOW);
            assertThat(next.graceEndsAt()).as("grace ends").isEqualTo(NOW.plus(Duration.ofDays(7)));
            assertThat(next.email()).as("email").isEqualTo(EmailTemplate.QUOTA_GRACE);
        }

        @Test
        void shouldStayNormalWithoutAnAllowanceOrWithoutEvents() {
            // THEN
            assertThat(next(null, 5_000_000, null).state()).as("no limit").isEqualTo(Quotas.State.NORMAL);
            assertThat(next(null, 0, 0L).state()).as("no events of a feature the plan does not include")
                    .isEqualTo(Quotas.State.NORMAL);
            assertThat(next(null, 1, 0L).state()).as("events of a feature the plan does not include")
                    .isEqualTo(Quotas.State.GRACE);
        }
    }

    @Nested
    class FromSoft {

        @Test
        void shouldNotWarnTwice() {
            // WHEN
            final Quotas.Next next = next(stored(Quotas.State.SOFT), 900, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.SOFT);
            assertThat(next.softAt()).as("soft since").isEqualTo(SOFT_AT);
            assertThat(next.email()).as("email").isNull();
        }

        @Test
        void shouldStartTheGracePeriodAtTheAllowance() {
            // WHEN
            final Quotas.Next next = next(stored(Quotas.State.SOFT), 1000, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.GRACE);
            assertThat(next.softAt()).as("soft since").isEqualTo(SOFT_AT);
            assertThat(next.email()).as("email").isEqualTo(EmailTemplate.QUOTA_GRACE);
        }
    }

    @Nested
    class FromGrace {

        @Test
        void shouldKeepAcceptingEventsUntilTheGracePeriodEnds() {
            // WHEN: two days into a seven-day grace period, far above the allowance
            final Quotas.Next next = next(stored(Quotas.State.GRACE), 5000, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.GRACE);
            assertThat(next.graceEndsAt()).as("grace ends").isEqualTo(GRACE_AT.plus(Duration.ofDays(7)));
            assertThat(next.email()).as("email").isNull();
        }

        @Test
        void shouldRefuseEventsOnceTheGracePeriodEndedAboveTheAllowance() {
            // GIVEN: a grace period that ended an hour ago
            final Quotas.Stored ended = new Quotas.Stored(PERIOD, Quotas.State.GRACE, SOFT_AT,
                    NOW.minus(Duration.ofDays(7)), NOW.minus(Duration.ofHours(1)), null);

            // WHEN
            final Quotas.Next next = next(ended, 1000, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.HARD);
            assertThat(next.hardAt()).as("refused since").isEqualTo(NOW);
            assertThat(next.graceEndsAt()).as("grace ended").isEqualTo(NOW.minus(Duration.ofHours(1)));
            assertThat(next.email()).as("email").isEqualTo(EmailTemplate.QUOTA_HARD);
        }

        @Test
        void shouldLiftTheLimitWhenAnUpgradeRaisesTheAllowanceDuringTheGracePeriod() {
            // WHEN: the same events against a larger allowance
            final Quotas.Next soft = next(stored(Quotas.State.GRACE), 1200, 1500L);
            final Quotas.Next normal = next(stored(Quotas.State.GRACE), 1200, 10_000L);

            // THEN: no email; the states are below the allowance again
            assertThat(soft.state()).as("state within the soft limit").isEqualTo(Quotas.State.SOFT);
            assertThat(soft.email()).as("email").isNull();
            assertThat(normal.state()).as("state below the soft limit").isEqualTo(Quotas.State.NORMAL);
            assertThat(normal.email()).as("email").isNull();
        }
    }

    @Nested
    class FromHard {

        @Test
        void shouldStayRefusedWithoutAnotherEmail() {
            // WHEN
            final Quotas.Next next = next(stored(Quotas.State.HARD), 1100, 1000L);

            // THEN
            assertThat(next.state()).as("state").isEqualTo(Quotas.State.HARD);
            assertThat(next.hardAt()).as("refused since").isEqualTo(Instant.parse("2026-12-17T05:00:00Z"));
            assertThat(next.email()).as("email").isNull();
        }

        @Test
        void shouldLiftTheLimitAfterAnUpgradeOrInANewPeriod() {
            // THEN
            assertThat(next(stored(Quotas.State.HARD), 1100, 100_000L).state()).as("after an upgrade")
                    .isEqualTo(Quotas.State.NORMAL);
            assertThat(next(null, 10, 1000L).state()).as("in a new period").isEqualTo(Quotas.State.NORMAL);
        }
    }
}

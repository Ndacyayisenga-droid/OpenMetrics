package com.openmetrics.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.identity.IdentityProviderAdmin.SecondFactor;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@link SecondFactors}: what it asks the provider, and how long it keeps the answer. */
class SecondFactorsTests {

    private static final UUID USER = UUID.fromString("0193b9e8-3c2a-7b10-8a21-9f0e1d2c3b4a");

    /** The provider: the answer to give, and the subjects it was asked about. */
    private static final class Provider implements IdentityProviderAdmin {

        private SecondFactor answer = SecondFactor.MISSING;

        private final List<String> asked = new ArrayList<>();

        @Override
        public InviteeAccount prepareInvitee(final String email) {
            return InviteeAccount.SELF_SERVICE;
        }

        @Override
        public SecondFactor secondFactor(final String subject) {
            asked.add(subject);
            return answer;
        }

        @Override
        public boolean managesSessions() {
            return false;
        }

        @Override
        public List<IdentitySession> sessions(final String subject) {
            return List.of();
        }

        @Override
        public void endSession(final String sessionId) {
            // not needed
        }
    }

    /** A clock whose time the test moves. */
    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-12-28T10:00:00Z");

        void advance(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** The users table: subjects by user ID. */
    private static JdbcTemplate users(final Map<UUID, String> subjects) {
        return new JdbcTemplate() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> queryForList(final String sql, final Class<T> elementType, final Object... args) {
                final String subject = subjects.get((UUID) args[0]);
                return subject == null ? List.of() : List.of((T) subject);
            }
        };
    }

    private final Provider provider = new Provider();

    private final MovableClock clock = new MovableClock();

    private final SecondFactors secondFactors = new SecondFactors(provider, users(Map.of(USER, "zitadel-42")), clock);

    @Test
    void shouldAskTheProviderAboutTheUsersSubject() {
        // GIVEN
        provider.answer = SecondFactor.SET_UP;

        // WHEN
        final SecondFactor answer = secondFactors.check(USER);

        // THEN
        assertThat(answer).as("answer").isEqualTo(SecondFactor.SET_UP);
        assertThat(provider.asked).as("subjects asked about").containsExactly("zitadel-42");
    }

    @Test
    void shouldKeepASecondFactorForFiveMinutes() {
        // GIVEN
        provider.answer = SecondFactor.SET_UP;
        secondFactors.check(USER);
        provider.answer = SecondFactor.MISSING;

        // WHEN
        clock.advance(SecondFactors.SET_UP_FOR.minusSeconds(1));
        final SecondFactor kept = secondFactors.check(USER);
        clock.advance(Duration.ofSeconds(1));
        final SecondFactor renewed = secondFactors.check(USER);

        // THEN
        assertThat(kept).as("answer within five minutes").isEqualTo(SecondFactor.SET_UP);
        assertThat(renewed).as("answer afterwards").isEqualTo(SecondFactor.MISSING);
        assertThat(provider.asked).as("questions").hasSize(2);
    }

    @Test
    void shouldKeepAMissingSecondFactorOnlyBriefly() {
        // GIVEN
        secondFactors.check(USER);
        provider.answer = SecondFactor.SET_UP;

        // WHEN
        final SecondFactor kept = secondFactors.check(USER);
        clock.advance(SecondFactors.MISSING_FOR);
        final SecondFactor renewed = secondFactors.check(USER);

        // THEN
        assertThat(kept).as("answer at once").isEqualTo(SecondFactor.MISSING);
        assertThat(renewed).as("answer after ten seconds").isEqualTo(SecondFactor.SET_UP);
    }

    @Test
    void shouldNotKeepAnUnknownAnswer() {
        // GIVEN
        provider.answer = SecondFactor.UNKNOWN;

        // WHEN
        secondFactors.check(USER);
        secondFactors.check(USER);

        // THEN
        assertThat(provider.asked).as("questions").hasSize(2);
    }

    @Test
    void shouldReportAnUnknownUserAsMissingWithoutAsking() {
        // WHEN
        final SecondFactor answer = secondFactors.check(UUID.randomUUID());

        // THEN
        assertThat(answer).as("answer").isEqualTo(SecondFactor.MISSING);
        assertThat(provider.asked).as("questions").isEmpty();
    }
}

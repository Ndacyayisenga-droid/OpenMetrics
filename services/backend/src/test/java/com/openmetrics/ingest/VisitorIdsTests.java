package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/** {@link VisitorIds}: one hash per client, site and local date, and the midnight carry-over. */
class VisitorIdsTests {

    private static final UUID SITE = UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-0000000000aa");

    private static final LocalDate DAY = LocalDate.of(2026, 12, 17);

    private static final InetAddress CLIENT = InetAddress.ofLiteral("203.0.113.7");

    private static final String FIREFOX = "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0";

    /** A different salt for every site and date, like the privacy module hands out, but repeatable. */
    static byte[] salt(final UUID siteId, final LocalDate localDate) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest((siteId + "/" + localDate).getBytes(StandardCharsets.UTF_8));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Visitor ids with {@link #salt} salts, for the tests of the classes that use them. */
    static VisitorIds visitorIds() {
        return new VisitorIds(VisitorIdsTests::salt);
    }

    private final VisitorIds visitorIds = visitorIds();

    @Test
    void shouldBeTheFirst64BitsOfTheHmacOfTheMappedAddressAndTheUserAgent() throws Exception {
        // GIVEN: HMAC-SHA256(salt, ::ffff:203.0.113.7 ‖ user agent), computed independently
        final Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt(SITE, DAY), "HmacSHA256"));
        mac.update(HexFormat.of().parseHex("00000000000000000000ffffcb007107"));
        final long expected = ByteBuffer.wrap(mac.doFinal(FIREFOX.getBytes(StandardCharsets.UTF_8))).getLong();

        // WHEN / THEN
        assertThat(visitorIds.of(SITE, DAY, CLIENT, FIREFOX)).isEqualTo(expected);
    }

    @Test
    void shouldGiveTheSameClientTheSameIdOnTheSameDay() {
        assertThat(visitorIds.of(SITE, DAY, CLIENT, FIREFOX)).isEqualTo(visitorIds.of(SITE, DAY, CLIENT, FIREFOX))
                .isEqualTo(visitorIds().of(SITE, DAY, CLIENT, FIREFOX));
    }

    @Test
    void shouldGiveTheSameClientADifferentIdOnTheNextDay() {
        assertThat(visitorIds.of(SITE, DAY.plusDays(1), CLIENT, FIREFOX))
                .isNotEqualTo(visitorIds.of(SITE, DAY, CLIENT, FIREFOX));
    }

    @Test
    void shouldGiveTheSameClientADifferentIdOnAnotherSite() {
        assertThat(visitorIds.of(UUID.randomUUID(), DAY, CLIENT, FIREFOX))
                .isNotEqualTo(visitorIds.of(SITE, DAY, CLIENT, FIREFOX));
    }

    @Test
    void shouldTellClientsApartByAddressAndUserAgent() {
        final long id = visitorIds.of(SITE, DAY, CLIENT, FIREFOX);

        assertThat(visitorIds.of(SITE, DAY, InetAddress.ofLiteral("203.0.113.8"), FIREFOX)).as("address")
                .isNotEqualTo(id);
        assertThat(visitorIds.of(SITE, DAY, CLIENT, FIREFOX + " ")).as("user agent").isNotEqualTo(id);
        assertThat(visitorIds.of(SITE, DAY, InetAddress.ofLiteral("2001:db8::7"), FIREFOX)).as("IPv6")
                .isNotEqualTo(id);
    }

    @Test
    void shouldHashAMissingUserAgentAsEmpty() {
        assertThat(visitorIds.of(SITE, DAY, CLIENT, null)).isEqualTo(visitorIds.of(SITE, DAY, CLIENT, ""));
    }

    @Test
    void shouldReadEachSaltOnce() {
        // GIVEN
        final List<LocalDate> reads = new ArrayList<>();
        final VisitorIds counting = new VisitorIds((siteId, localDate) -> {
            reads.add(localDate);
            return salt(siteId, localDate);
        });

        // WHEN
        counting.of(SITE, DAY, CLIENT, FIREFOX);
        counting.of(SITE, DAY, InetAddress.ofLiteral("198.51.100.1"), null);
        counting.of(SITE, DAY.plusDays(1), CLIENT, FIREFOX);

        // THEN
        assertThat(reads).containsExactly(DAY, DAY.plusDays(1));
    }

    @Test
    void shouldPassOnAFailedSaltReadAndTryAgainNextTime() {
        // GIVEN
        final List<LocalDate> reads = new ArrayList<>();
        final VisitorIds failingOnce = new VisitorIds((siteId, localDate) -> {
            reads.add(localDate);
            if (reads.size() == 1) {
                throw new DataAccessResourceFailureException("PostgreSQL is down");
            }
            return salt(siteId, localDate);
        });

        // WHEN / THEN
        assertThatThrownBy(() -> failingOnce.of(SITE, DAY, CLIENT, FIREFOX))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(failingOnce.of(SITE, DAY, CLIENT, FIREFOX)).isEqualTo(visitorIds.of(SITE, DAY, CLIENT, FIREFOX));
        assertThat(reads).hasSize(2);
    }

    /** Section 6.3: a visit across local midnight keeps the previous day's id. */
    @Nested
    class MidnightCarryOver {

        /** Berlin is UTC+1 in December: local midnight between the 17th and the 18th is 23:00 UTC. */
        private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

        private static final LocalDate NEXT_DAY = DAY.plusDays(1);

        /** A time on the evening of the 17th or the morning of the 18th, Berlin time. */
        private static Instant at(final String localTime) {
            final LocalDate date = localTime.startsWith("23:") ? DAY : NEXT_DAY;
            return LocalDateTime.of(date, LocalTime.parse(localTime)).atZone(BERLIN).toInstant();
        }

        private long event(final VisitorIds ids, final String localTime) {
            return ids.of(SITE, BERLIN, at(localTime), CLIENT, FIREFOX);
        }

        private final long yesterday = visitorIds.of(SITE, DAY, CLIENT, FIREFOX);

        private final long today = visitorIds.of(SITE, NEXT_DAY, CLIENT, FIREFOX);

        @Test
        void shouldHashWithTheEventsLocalDateOutsideTheWindow() {
            assertThat(event(visitorIds(), "23:10")).isEqualTo(yesterday);
            assertThat(event(visitorIds(), "00:10")).as("not active before midnight").isEqualTo(today);
        }

        @Test
        void shouldKeepThePreviousDaysIdForAVisitorActiveJustBeforeMidnight() {
            // GIVEN
            final VisitorIds ids = visitorIds();
            event(ids, "23:50");

            // WHEN / THEN
            assertThat(event(ids, "00:10")).isEqualTo(yesterday);
        }

        @Test
        void shouldCarryOverAtTheMostThirtyMinutesAfterTheLastEvent() {
            final VisitorIds within = visitorIds();
            event(within, "23:59:59");
            assertThat(event(within, "00:29:59")).as("30 minutes later").isEqualTo(yesterday);

            final VisitorIds after = visitorIds();
            event(after, "23:59:59");
            assertThat(event(after, "00:30:00")).as("30 minutes and 1 second later").isEqualTo(today);

            final VisitorIds gap = visitorIds();
            event(gap, "23:45");
            assertThat(event(gap, "00:16")).as("31 minutes later").isEqualTo(today);
        }

        @Test
        void shouldNotRememberVisitorsActiveEarlierInTheEvening() {
            // GIVEN: 23:29 is before the last 30 minutes of the day; the visitor comes back within 30 minutes
            final VisitorIds ids = visitorIds();
            event(ids, "23:29");

            // WHEN / THEN
            assertThat(event(ids, "23:58")).isEqualTo(yesterday);
            assertThat(event(ids, "00:20")).as("active at 23:58").isEqualTo(yesterday);
        }

        @Test
        void shouldKeepTheIdAfterTheWindowWhileTheVisitGoesOn() {
            // GIVEN
            final VisitorIds ids = visitorIds();
            event(ids, "23:55");
            event(ids, "00:20");

            // WHEN / THEN
            assertThat(event(ids, "00:45")).as("25 minutes after the last event").isEqualTo(yesterday);
            assertThat(event(ids, "01:10")).as("the visit still goes on").isEqualTo(yesterday);
            assertThat(event(ids, "01:41")).as("after a gap of 31 minutes: a new visit").isEqualTo(today);
        }

        @Test
        void shouldCarryOverOnlyTheSameClientOnTheSameSite() {
            // GIVEN
            final VisitorIds ids = visitorIds();
            event(ids, "23:50");
            final UUID otherSite = UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-0000000000bb");

            // WHEN / THEN
            assertThat(ids.of(SITE, BERLIN, at("00:10"), InetAddress.ofLiteral("203.0.113.8"), FIREFOX))
                    .as("another client").isEqualTo(visitorIds.of(SITE, NEXT_DAY, InetAddress.ofLiteral(
                            "203.0.113.8"), FIREFOX));
            assertThat(ids.of(otherSite, BERLIN, at("00:10"), CLIENT, FIREFOX)).as("another site")
                    .isEqualTo(visitorIds.of(otherSite, NEXT_DAY, CLIENT, FIREFOX));
        }

        @Test
        void shouldForgetEverythingOnRestart() {
            // GIVEN: the documented limitation
            event(visitorIds(), "23:50");

            // WHEN / THEN
            assertThat(event(visitorIds(), "00:10")).isEqualTo(today);
        }

        @Test
        void shouldReadThePreviousDaysSaltOnlyForSitesActiveBeforeMidnight() {
            // GIVEN
            final List<LocalDate> reads = new ArrayList<>();
            final VisitorIds counting = new VisitorIds((siteId, localDate) -> {
                reads.add(localDate);
                return salt(siteId, localDate);
            });

            // WHEN: nothing on the evening, then events in the window
            event(counting, "00:05");
            event(counting, "00:10");

            // THEN
            assertThat(reads).containsExactly(NEXT_DAY);
        }
    }
}

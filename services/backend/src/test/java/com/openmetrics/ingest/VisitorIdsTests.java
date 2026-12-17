package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/** {@link VisitorIds}: one hash per client, site and local date. */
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
}

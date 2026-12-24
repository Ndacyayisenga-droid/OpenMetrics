package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.Jobs;
import com.openmetrics.privacy.salts.DailySalts;
import com.openmetrics.privacy.salts.TestDailySalts;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Visitor-hashing salts in PostgreSQL (docs/ARCHITECTURE.md sections 6.1 and 9.3): {@link DailySalts} creates one
 * salt per site and local date, and {@link SaltCleanup} keeps only each site's current and previous local date.
 * Both use a fixed clock; every test creates its own sites.
 */
@SpringBootTest
class SaltsIntegrationTests extends AbstractIntegrationTest {

    /** 2026-12-17 23:30 UTC: still the 17th in UTC and New York, already the 18th in Berlin and Kiritimati. */
    private static final Instant NOW = Instant.parse("2026-12-17T23:30:00Z");

    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Jobs jobs;

    private final List<UUID> organizations = new ArrayList<>();

    @AfterEach
    void deleteSites() {
        organizations.forEach(organization -> jdbc.update("DELETE FROM organizations WHERE id = ?", organization));
    }

    private UUID site(final String timezone) {
        final UUID organization = jdbc.queryForObject(
                "INSERT INTO organizations (name) VALUES ('Salt tests') RETURNING id", UUID.class);
        organizations.add(organization);
        return jdbc.queryForObject("INSERT INTO sites (organization_id, name, timezone) VALUES (?, 'Shop', ?) "
                + "RETURNING id", UUID.class, organization, timezone);
    }

    private DailySalts salts() {
        return TestDailySalts.of(jdbc, new SecureRandom(), CLOCK);
    }

    private void storeSalts(final UUID site, final LocalDate from, final LocalDate to) {
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            jdbc.update("INSERT INTO daily_salts (site_id, local_date, salt) VALUES (?, ?, ?)", site, date,
                    new byte[DailySalts.LENGTH]);
        }
    }

    private List<LocalDate> storedDates(final UUID site) {
        return jdbc.queryForList("SELECT local_date FROM daily_salts WHERE site_id = ? ORDER BY local_date",
                LocalDate.class, site);
    }

    @Test
    void shouldCreateA32ByteSaltOnFirstUseAndKeepIt() {
        // GIVEN
        final UUID site = site("Europe/Berlin");
        final LocalDate day = LocalDate.of(2026, 12, 18);

        // WHEN
        final byte[] first = salts().salt(site, day);
        final byte[] again = salts().salt(site, day);

        // THEN
        assertThat(first).hasSize(DailySalts.LENGTH).isEqualTo(again).isNotEqualTo(new byte[DailySalts.LENGTH]);
        assertThat(storedDates(site)).containsExactly(day);
    }

    @Test
    void shouldCreateADifferentSaltPerSiteAndDate() {
        // GIVEN
        final UUID site = site("UTC");
        final UUID other = site("UTC");
        final LocalDate day = LocalDate.of(2026, 12, 17);

        // WHEN
        final byte[] salt = salts().salt(site, day);

        // THEN
        assertThat(salts().salt(site, day.minusDays(1))).as("previous day").isNotEqualTo(salt);
        assertThat(salts().salt(other, day)).as("other site").isNotEqualTo(salt);
    }

    @Test
    void shouldHandOutTheSaltStoredFirstWhenInstancesCreateItAtOnce() throws Exception {
        // GIVEN: eight instances, each with its own random source
        final UUID site = site("UTC");
        final LocalDate day = LocalDate.of(2026, 12, 17);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Callable<byte[]>> instances = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            final DailySalts instance = TestDailySalts.of(jdbc, new SecureRandom(), CLOCK);
            instances.add(() -> {
                start.await();
                return instance.salt(site, day);
            });
        }

        // WHEN
        final List<byte[]> salts = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(instances.size())) {
            final List<Future<byte[]>> futures = new ArrayList<>();
            instances.forEach(instance -> futures.add(executor.submit(instance)));
            start.countDown();
            for (final Future<byte[]> future : futures) {
                salts.add(future.get());
            }
        }

        // THEN
        final byte[] stored = jdbc.queryForObject(
                "SELECT salt FROM daily_salts WHERE site_id = ? AND local_date = ?", byte[].class, site, day);
        assertThat(salts).allSatisfy(salt -> assertThat(salt).isEqualTo(stored));
    }

    @Test
    void shouldHandOutTheOtherInstancesSaltWhenItWasStoredFirst() {
        // GIVEN: another instance stores its salt after this one found none, while this one draws its own
        final UUID site = site("UTC");
        final LocalDate day = LocalDate.of(2026, 12, 17);
        final byte[] theirs = new byte[DailySalts.LENGTH];
        Arrays.fill(theirs, (byte) 7);
        final SecureRandom racing = new SecureRandom() {
            @Override
            public void nextBytes(final byte[] bytes) {
                jdbc.update("INSERT INTO daily_salts (site_id, local_date, salt) VALUES (?, ?, ?)", site, day, theirs);
                Arrays.fill(bytes, (byte) 1);
            }
        };

        // WHEN
        final byte[] salt = TestDailySalts.of(jdbc, racing, CLOCK).salt(site, day);

        // THEN
        assertThat(salt).isEqualTo(theirs);
    }

    @Test
    void shouldRefuseDatesWhoseSaltsAreAlreadyDeletedOrTooFarAhead() {
        // GIVEN
        final UUID site = site("UTC");
        final DailySalts salts = salts();

        // WHEN / THEN: today in UTC is 2026-12-17; local dates range from the 15th to the 18th
        assertThatThrownBy(() -> salts.salt(site, LocalDate.of(2026, 12, 14)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> salts.salt(site, LocalDate.of(2026, 12, 19)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(salts.salt(site, LocalDate.of(2026, 12, 15))).hasSize(DailySalts.LENGTH);
        assertThat(salts.salt(site, LocalDate.of(2026, 12, 18))).hasSize(DailySalts.LENGTH);
    }

    @Test
    void shouldRefuseASaltForASiteThatDoesNotExist() {
        assertThatThrownBy(() -> salts().salt(UUID.randomUUID(), LocalDate.of(2026, 12, 17)))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldKeepOnlyTheCurrentLocalDateOfEachSiteAndThePreviousOneDuringTheCarryOverWindow() {
        // GIVEN: salts from the 10th to the 19th for sites around the world
        final UUID utc = site("UTC");
        final UUID berlin = site("Europe/Berlin");
        final UUID newYork = site("America/New_York");
        final UUID kiritimati = site("Pacific/Kiritimati");
        final UUID pagoPago = site("Pacific/Pago_Pago");
        for (final UUID site : List.of(utc, berlin, newYork, kiritimati, pagoPago)) {
            storeSalts(site, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 19));
        }

        // WHEN
        final int deleted = new SaltCleanup(jdbc, jobs, CLOCK).deleteExpired();

        // THEN: 23:30 UTC on the 17th is the 17th in UTC, New York and Pago Pago; 00:30 on the 18th in Berlin, within
        // the carry-over window and its margin; 13:30 on the 18th in Kiritimati
        assertThat(storedDates(utc)).as("UTC").startsWith(LocalDate.of(2026, 12, 17));
        assertThat(storedDates(newYork)).as("New York").startsWith(LocalDate.of(2026, 12, 17));
        assertThat(storedDates(pagoPago)).as("Pago Pago").startsWith(LocalDate.of(2026, 12, 17));
        assertThat(storedDates(berlin)).as("Berlin").startsWith(LocalDate.of(2026, 12, 17));
        assertThat(storedDates(kiritimati)).as("Kiritimati").startsWith(LocalDate.of(2026, 12, 18));
        assertThat(deleted).as("deleted, with leftovers of other tests").isGreaterThanOrEqualTo(4 * 7 + 8);
    }

    @Test
    void shouldDeleteThePreviousDatesSaltOnceTheWindowAndItsMarginHavePassed() {
        // GIVEN: Berlin is UTC+1 in December; the window and its margin end at 00:45 local, 23:45 UTC
        final UUID site = site("Europe/Berlin");
        storeSalts(site, LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18));
        final Instant endOfMargin = Instant.parse("2026-12-17T23:45:00Z");

        // WHEN / THEN
        new SaltCleanup(jdbc, jobs, Clock.fixed(endOfMargin.minusSeconds(1), ZoneOffset.UTC)).deleteExpired();
        assertThat(storedDates(site)).as("00:44:59").containsExactly(LocalDate.of(2026, 12, 17),
                LocalDate.of(2026, 12, 18));
        new SaltCleanup(jdbc, jobs, Clock.fixed(endOfMargin, ZoneOffset.UTC)).deleteExpired();
        assertThat(storedDates(site)).as("00:45").containsExactly(LocalDate.of(2026, 12, 18));
    }

    @Test
    void shouldDeleteNothingMoreWhenRunAgain() {
        // GIVEN
        final UUID site = site("Europe/Berlin");
        storeSalts(site, LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 18));
        final SaltCleanup cleanup = new SaltCleanup(jdbc, jobs, CLOCK);
        cleanup.deleteExpired();

        // WHEN / THEN
        assertThat(cleanup.deleteExpired()).isZero();
        assertThat(storedDates(site)).containsExactly(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18));
    }

    @Test
    void shouldCountAnUnknownTimezoneAsUtcLikeIngest() {
        // GIVEN: a timezone that Java does not know (the sites module refuses such values)
        final UUID site = site("UTC");
        jdbc.update("UPDATE sites SET timezone = 'Mars/Olympus_Mons' WHERE id = ?", site);
        storeSalts(site, LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 17));

        // WHEN
        new SaltCleanup(jdbc, jobs, CLOCK).deleteExpired();

        // THEN
        assertThat(storedDates(site)).containsExactly(LocalDate.of(2026, 12, 17));
    }
}

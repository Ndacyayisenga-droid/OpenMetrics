package com.openmetrics.stats;

import com.openmetrics.sites.SiteAccess.ReadableSite;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The events of the stats integration tests, written straight to ClickHouse, for a new site in Europe/Berlin on two
 * local dates. Their numbers are known: visitor 1 on both dates and visitor 2 on the second, a pageview and a signup
 * stored twice, and events that are never counted (a bot, another environment, another site, the date before).
 *
 * <p>Test classes share the containers. A rollup built by one class is not rebuilt when another inserts events on a
 * built day later, which cannot happen outside tests (only closed days are built), so tests that expect raw numbers
 * read through {@link #raw}.
 */
final class StatsDataset {

    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
            .withZone(ZoneOffset.UTC);

    private StatsDataset() {
    }

    /**
     * Inserts the events of a new site.
     *
     * @return the site
     */
    static ReadableSite insert(final DataSource clickHouse, final LocalDate first, final LocalDate second) {
        return insert(clickHouse, new ReadableSite(UUID.randomUUID(), UUID.randomUUID(), BERLIN.getId(), "EUR"), first,
                second);
    }

    /**
     * Inserts the events of the given site, which is in Europe/Berlin.
     *
     * @return the site
     */
    static ReadableSite insert(final DataSource clickHouse, final ReadableSite site, final LocalDate first,
            final LocalDate second) {
        final JdbcTemplate jdbc = new JdbcTemplate(clickHouse);
        final UUID signup = UUID.randomUUID();
        // visitor, date, local time, name, path, referrer, utm_source, country, device, browser, os, bot
        insert(jdbc, site.siteId(), "production", 1, first, "20:30", "pageview", "/pricing", "google.com", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        insert(jdbc, site.siteId(), "production", 1, first, "23:30", "pageview", "/", "shop.example.com", "", "DE",
                "desktop", "Firefox", "Linux", false, UUID.randomUUID());
        final UUID pageview = UUID.randomUUID();
        insert(jdbc, site.siteId(), "production", 1, second, "09:10", "pageview", "/", "", "", "DE", "desktop",
                "Firefox", "Linux", false, pageview);
        insert(jdbc, site.siteId(), "production", 2, second, "09:50", "pageview", "/pricing", "google.com",
                "newsletter", "", "mobile", "Safari", "iOS", false, UUID.randomUUID());
        // Stored twice, as after a retry the deduplication missed: counted once.
        insert(jdbc, site.siteId(), "production", 1, second, "09:10", "pageview", "/", "", "", "DE", "desktop",
                "Firefox", "Linux", false, pageview);
        insert(jdbc, site.siteId(), "production", 2, second, "14:00", "signup", "/", "", "", "", "mobile", "Safari",
                "iOS", false, signup);
        insert(jdbc, site.siteId(), "production", 2, second, "14:00", "signup", "/", "", "", "", "mobile", "Safari",
                "iOS", false, signup);
        // Never counted: a bot, another environment, another site, a date before the range.
        insert(jdbc, site.siteId(), "production", 3, second, "10:00", "pageview", "/", "", "", "US", "desktop",
                "Chrome", "Linux", true, UUID.randomUUID());
        insert(jdbc, site.siteId(), "staging", 4, second, "10:00", "pageview", "/", "", "", "US", "desktop", "Chrome",
                "Linux", false, UUID.randomUUID());
        insert(jdbc, UUID.randomUUID(), "production", 5, second, "10:00", "pageview", "/", "", "", "US", "desktop",
                "Chrome", "Linux", false, UUID.randomUUID());
        insert(jdbc, site.siteId(), "production", 6, first.minusDays(1), "10:00", "pageview", "/", "", "", "US",
                "desktop", "Chrome", "Linux", false, UUID.randomUUID());
        return site;
    }

    /** Inserts one event; the local time is in Berlin. */
    static void insert(final JdbcTemplate jdbc, final UUID siteId, final String environment, final long visitor,
            final LocalDate date, final String time, final String name, final String path, final String referrer,
            final String utmSource, final String country, final String device, final String browser, final String os,
            final boolean bot, final UUID eventId) {
        final String at = UTC.format(date.atTime(LocalTime.parse(time)).atZone(BERLIN).toInstant());
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name,
                    visitor_id, hostname, pathname, referrer_host, utm_source, country_code, device_type, browser, os,
                    is_bot, validation_status, ingest_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'shop.example.com', ?, ?, ?, ?, ?, ?, ?, ?, 'unvalidated', 'test')
                """, siteId.toString(), environment, date.toString(), at, at, eventId.toString(), name, visitor, path,
                referrer, utmSource, country, device, browser, os, bot);
    }

    /** A repository that reads every day from the raw events. */
    static StatsRepository raw(final DataSource clickHouse, final StatsProperties limits) {
        return new StatsRepository(clickHouse, limits, new RollupWindow(new JdbcTemplate()) {

            @Override
            RollupWindow.@Nullable Days current() {
                return null;
            }

            @Override
            RollupWindow.@Nullable Days current(final String rollup) {
                return null;
            }
        });
    }
}

package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.AbstractIntegrationTest;
import com.openmetrics.ClickHouse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link ClickHouseEventWriter} against ClickHouse: every column of an event is stored as it was enriched, and the
 * insert is acknowledged only once the rows can be read. Each test uses its own random site.
 */
@SpringBootTest
class ClickHouseEventWriterIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    @Autowired
    private ClickHouseEventWriter writer;

    private JdbcTemplate jdbc;

    private EventSource source;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(clickHouse);
        source = new EventSource(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "production",
                "Europe/Berlin");
    }

    private static EnrichedEvent purchase(final UUID eventId) {
        final Instant received = Instant.parse("2026-12-17T10:15:30.123Z");
        final ValidatedEvent event = new ValidatedEvent(eventId, "purchase", "https://shop.example.com/done",
                "https://www.google.com/", received, received, 3, new ValidatedEvent.Revenue(new BigDecimal("49.99"),
                        "EUR"),
                new ValidatedEvent.Properties(Map.of("plan", "premium", "cart.coupon", "WINTER"),
                        Map.of("items", 3.0, "cart.value", 59.99), Map.of("is_trial", false),
                        Map.of("tags", List.of("gift", "express")), List.of("discount_code"),
                        Map.of("plan", "string", "cart.coupon", "string", "items", "integer", "cart.value", "decimal",
                                "is_trial", "boolean", "tags", "string[]", "discount_code", "null")),
                true);
        return new EnrichedEvent(event, LocalDate.of(2026, 12, 17), received, -1L,
                new PageUrls.Page("shop.example.com", "/done", new PageUrls.Utm("news", "email", "winter", "boots",
                        "hero")),
                new PageUrls.Referrer("www.google.com", "/"), "email",
                new Locations.Location("DE", "Bavaria", "Munich"),
                new UserAgents.Agent("Firefox", "133", "macOS", "15", "desktop", false));
    }

    @Test
    void shouldStoreEveryColumnOfAnEvent() {
        // GIVEN
        final UUID eventId = UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e");

        // WHEN
        writer.write(source, List.of(purchase(eventId)));

        // THEN: readable at once, because the insert waited for the flush
        final Map<String, Object> row = jdbc.queryForMap("""
                SELECT toString(site_id) AS site, environment, toString(local_date) AS local_date,
                    toString(timestamp) AS timestamp, toString(received_at) AS received_at, toString(event_id) AS id,
                    name, toString(visitor_id) AS visitor, hostname, pathname, referrer_host, referrer_path, channel,
                    utm_source, utm_medium, utm_campaign, utm_term, utm_content, country_code, region, city, browser,
                    browser_version, os, os_version, device_type,
                    props_string['plan'] AS plan, props_string['cart.coupon'] AS coupon,
                    props_number['items'] AS items, props_number['cart.value'] AS cart_value,
                    props_bool['is_trial'] AS is_trial, mapContains(props_bool, 'is_trial') AS has_is_trial,
                    arrayStringConcat(props_array['tags'], ',') AS tags, arrayStringConcat(props_null, ',') AS nulls,
                    toString(revenue_amount) AS revenue, revenue_currency, schema_version,
                    toString(validation_status) AS status, is_bot, ingest_version
                FROM events WHERE site_id = ?
                """, source.siteId().toString());
        assertThat(row)
                .containsEntry("site", source.siteId().toString())
                .containsEntry("environment", "production")
                .containsEntry("local_date", "2026-12-17")
                .containsEntry("timestamp", "2026-12-17 10:15:30.123")
                .containsEntry("received_at", "2026-12-17 10:15:30.123")
                .containsEntry("id", eventId.toString())
                .containsEntry("name", "purchase")
                .containsEntry("visitor", "18446744073709551615")
                .containsEntry("hostname", "shop.example.com")
                .containsEntry("pathname", "/done")
                .containsEntry("referrer_host", "www.google.com")
                .containsEntry("referrer_path", "/")
                .containsEntry("channel", "email")
                .containsEntry("utm_source", "news")
                .containsEntry("utm_medium", "email")
                .containsEntry("utm_campaign", "winter")
                .containsEntry("utm_term", "boots")
                .containsEntry("utm_content", "hero")
                .containsEntry("country_code", "DE")
                .containsEntry("region", "Bavaria")
                .containsEntry("city", "Munich")
                .containsEntry("browser", "Firefox")
                .containsEntry("browser_version", "133")
                .containsEntry("os", "macOS")
                .containsEntry("os_version", "15")
                .containsEntry("device_type", "desktop")
                .containsEntry("plan", "premium")
                .containsEntry("coupon", "WINTER")
                .containsEntry("tags", "gift,express")
                .containsEntry("nulls", "discount_code")
                .containsEntry("revenue", "49.99")
                .containsEntry("revenue_currency", "EUR")
                .containsEntry("status", "warned")
                .containsEntry("ingest_version", "dev");
        assertThat(((Number) row.get("items")).doubleValue()).as("items").isEqualTo(3.0);
        assertThat(((Number) row.get("cart_value")).doubleValue()).as("cart.value").isEqualTo(59.99);
        assertThat(row.get("is_trial")).as("is_trial").isEqualTo(false);
        assertThat(row.get("has_is_trial")).as("is_trial stored").isIn(true, 1, (short) 1, (byte) 1);
        assertThat(((Number) row.get("schema_version")).intValue()).as("schema_version").isEqualTo(3);
        assertThat(row.get("is_bot")).as("is_bot").isEqualTo(false);
    }

    @Test
    void shouldStoreAnEventWithoutOptionalValues() {
        // GIVEN
        final Instant received = Instant.parse("2026-12-17T10:15:30Z");
        final ValidatedEvent event = new ValidatedEvent(UUID.randomUUID(), "signup", null, null, received, received,
                null, null, ValidatedEvent.Properties.NONE, false);

        // WHEN
        writer.write(source, List.of(new EnrichedEvent(event, LocalDate.of(2026, 12, 17), received, 42L,
                PageUrls.Page.NONE, PageUrls.Referrer.NONE, "direct", Locations.Location.UNKNOWN,
                new UserAgents.Agent("", "", "", "", "", true))));

        // THEN
        final Map<String, Object> row = jdbc.queryForMap("""
                SELECT visitor_id, revenue_amount IS NULL AS no_revenue, revenue_currency, schema_version IS NULL
                    AS no_schema, toString(validation_status) AS status, is_bot, length(props_string) AS strings,
                    length(props_null) AS nulls
                FROM events WHERE site_id = ?
                """, source.siteId().toString());
        assertThat(((Number) row.get("visitor_id")).longValue()).isEqualTo(42L);
        assertThat(row.get("revenue_currency")).isEqualTo("");
        assertThat(row.get("status")).isEqualTo("unvalidated");
        assertThat(row.get("is_bot")).isEqualTo(true);
        assertThat(((Number) row.get("strings")).intValue()).isZero();
        assertThat(((Number) row.get("nulls")).intValue()).isZero();
        assertThat(row.get("no_revenue")).isIn(true, 1, (short) 1, (byte) 1);
        assertThat(row.get("no_schema")).isIn(true, 1, (short) 1, (byte) 1);
    }

    @Test
    void shouldStoreEveryEventOfABatch() {
        // WHEN
        writer.write(source, List.of(purchase(UUID.randomUUID()), purchase(UUID.randomUUID()),
                purchase(UUID.randomUUID())));

        // THEN
        assertThat(jdbc.queryForObject("SELECT count() FROM events WHERE site_id = ?", Long.class,
                source.siteId().toString())).isEqualTo(3);
    }

    @Test
    void shouldInsertAsynchronouslyAndWaitForTheFlushWithoutValuesInTheQueryText() {
        // GIVEN
        final UUID eventId = UUID.randomUUID();

        // WHEN
        writer.write(source, List.of(purchase(eventId)));

        // THEN: the insert's settings and text as ClickHouse logged them; the rows travel as data. Only the writer's
        // inserts, by their column list: other tests insert into events too.
        jdbc.execute("SYSTEM FLUSH LOGS");
        final List<Map<String, Object>> inserts = jdbc.queryForList("""
                SELECT query, Settings['async_insert'] AS async, Settings['wait_for_async_insert'] AS wait
                FROM system.query_log
                WHERE type = 'QueryFinish' AND query_kind = 'Insert' AND has(tables, currentDatabase() || '.events')
                    AND event_time > now() - INTERVAL 1 MINUTE AND startsWith(query, ?)
                """, ClickHouseEventWriter.INSERT.substring(0, ClickHouseEventWriter.INSERT.indexOf("SETTINGS")));
        assertThat(inserts).as("inserts into events").isNotEmpty().allSatisfy(insert -> {
            assertThat(insert).containsEntry("async", "1").containsEntry("wait", "1");
            assertThat((String) insert.get("query")).doesNotContain(eventId.toString(), "premium", "WINTER");
        });
    }
}

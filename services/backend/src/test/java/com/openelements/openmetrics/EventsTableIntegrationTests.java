package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks the ClickHouse {@code events} table ({@code db/clickhouse/V2}): its ordering key, partitioning
 * and retention TTL, and that an event with every property type is stored and read back.
 *
 * <p>ClickHouse has no transactions, so every test uses its own random site ID and reads only its rows.
 */
@SpringBootTest
class EventsTableIntegrationTests extends AbstractIntegrationTest {

    @Autowired
    @ClickHouse
    private DataSource clickHouse;

    private JdbcTemplate jdbc;

    private UUID site;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(clickHouse);
        site = UUID.randomUUID();
    }

    @Test
    void shouldUseTheHypothesisOrderingKeyAndMonthlyPartitions() {
        // WHEN
        final Map<String, Object> table = jdbc.queryForMap(
                "SELECT engine, sorting_key, partition_key FROM system.tables WHERE database = currentDatabase() AND name = 'events'");

        // THEN
        assertThat(table).as("events table")
                .containsEntry("engine", "MergeTree")
                .containsEntry("sorting_key", "site_id, environment, local_date, name, timestamp")
                .containsEntry("partition_key", "toYYYYMM(local_date)");
    }

    @Test
    void shouldExpireWholePartsAfter24Months() {
        // WHEN
        final String ddl = jdbc.queryForObject("SHOW CREATE TABLE events", String.class);

        // THEN
        assertThat(ddl).as("table definition")
                .contains("TTL local_date + toIntervalMonth(24)")
                .contains("ttl_only_drop_parts = 1");
    }

    @Test
    void shouldStoreAndReadAnEventWithEveryPropertyType() {
        // GIVEN
        final UUID eventId = UUID.fromString("0193b9e2-6c1d-7c4a-9f2e-6a1d2b3c4d5e");

        // WHEN
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, referrer_host, referrer_path, channel, utm_source, utm_medium, utm_campaign,
                    country_code, browser, browser_version, os, os_version, device_type,
                    props_string, props_number, props_bool, props_array, props_null,
                    revenue_amount, revenue_currency, schema_version, validation_status, is_bot, ingest_version)
                VALUES (?, 'production', '2026-12-11', '2026-12-11 10:15:30.123', '2026-12-11 10:15:30.456', ?, 'purchase',
                    18446744073709551615, 'shop.example.com', '/checkout/done', 'www.example.org', '/', 'referral',
                    'newsletter', 'email', 'winter', 'DE', 'Firefox', '133', 'macOS', '15', 'desktop',
                    map('plan', 'premium', 'cart.coupon', 'WINTER'),
                    map('items', 3, 'cart.value', 59.99),
                    map('is_trial', false),
                    map('tags', ['gift', 'express']),
                    ['discount_code'],
                    '49.9900', 'EUR', 3, 'valid', false, '0.1.0')
                """, site.toString(), eventId.toString());

        // THEN
        final Map<String, Object> row = jdbc.queryForMap("""
                SELECT toString(event_id) AS event_id, name, toString(timestamp) AS timestamp, visitor_id,
                    props_string['plan'] AS plan, props_string['cart.coupon'] AS coupon,
                    props_number['items'] AS items, props_number['cart.value'] AS cart_value,
                    props_bool['is_trial'] AS is_trial, mapContains(props_bool, 'is_trial') AS has_is_trial,
                    arrayStringConcat(props_array['tags'], ',') AS tags,
                    has(props_null, 'discount_code') AS discount_code_is_null,
                    revenue_amount, revenue_currency, schema_version, toString(validation_status) AS validation_status, is_bot
                FROM events WHERE site_id = ?
                """, site.toString());
        assertThat(row).as("stored event")
                .containsEntry("event_id", eventId.toString())
                .containsEntry("name", "purchase")
                .containsEntry("timestamp", "2026-12-11 10:15:30.123")
                .containsEntry("plan", "premium")
                .containsEntry("coupon", "WINTER")
                .containsEntry("tags", "gift,express")
                .containsEntry("revenue_currency", "EUR")
                .containsEntry("validation_status", "valid");
        assertThat(row.get("visitor_id").toString()).as("visitor ID uses the full UInt64 range")
                .isEqualTo("18446744073709551615");
        assertThat(((Number) row.get("items")).doubleValue()).as("integer property").isEqualTo(3.0);
        assertThat(((Number) row.get("cart_value")).doubleValue()).as("decimal property").isEqualTo(59.99);
        assertThat(row.get("is_trial")).as("boolean property").isEqualTo(false);
        assertThat(row.get("has_is_trial")).as("false is stored, not missing").isIn(true, 1, (short) 1, (byte) 1);
        assertThat(row.get("discount_code_is_null")).as("null property path").isIn(true, 1, (short) 1, (byte) 1);
        assertThat(new BigDecimal(row.get("revenue_amount").toString())).as("revenue in the original currency")
                .isEqualByComparingTo("49.99");
        assertThat(((Number) row.get("schema_version")).intValue()).as("schema version").isEqualTo(3);
        assertThat(row.get("is_bot")).as("bot flag").isEqualTo(false);
    }

    @Test
    void shouldStoreAnEventWithoutPropertiesOrRevenue() {
        // WHEN
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, validation_status, is_bot, ingest_version)
                VALUES (?, 'production', today(), now64(3), now64(3), generateUUIDv7(), 'pageview', 42,
                    'shop.example.com', '/', 'unvalidated', false, '0.1.0')
                """, site.toString());

        // THEN
        final Map<String, Object> row = jdbc.queryForMap("""
                SELECT length(props_string) AS strings, length(props_null) AS nulls, revenue_amount IS NULL AS no_revenue,
                    revenue_currency, schema_version IS NULL AS no_schema_version
                FROM events WHERE site_id = ?
                """, site.toString());
        assertThat(((Number) row.get("strings")).intValue()).as("string properties").isZero();
        assertThat(((Number) row.get("nulls")).intValue()).as("null paths").isZero();
        assertThat(row.get("no_revenue")).as("revenue is null").isIn(true, 1, (short) 1, (byte) 1);
        assertThat(row.get("revenue_currency")).as("revenue currency").isEqualTo("");
        assertThat(row.get("no_schema_version")).as("schema version is null").isIn(true, 1, (short) 1, (byte) 1);
    }

    @Test
    void shouldRejectAValidationStatusForRejectedEvents() {
        // WHEN / THEN
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, validation_status, is_bot, ingest_version)
                VALUES (?, 'production', today(), now64(3), now64(3), generateUUIDv7(), 'pageview', 42,
                    'shop.example.com', '/', 'rejected', false, '0.1.0')
                """, site.toString()))
                .as("rejected events are never stored")
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void shouldDropExpiredPartitionsAndKeepRecentOnes() {
        // GIVEN: one event older than the retention period and one from today
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, validation_status, is_bot, ingest_version)
                VALUES (?, 'production', '2020-01-15', '2020-01-15 12:00:00', '2020-01-15 12:00:00', generateUUIDv7(),
                    'pageview', 1, 'shop.example.com', '/', 'unvalidated', false, '0.1.0')
                """, site.toString());
        jdbc.update("""
                INSERT INTO events (site_id, environment, local_date, timestamp, received_at, event_id, name, visitor_id,
                    hostname, pathname, validation_status, is_bot, ingest_version)
                VALUES (?, 'production', today(), now64(3), now64(3), generateUUIDv7(), 'pageview', 2,
                    'shop.example.com', '/', 'unvalidated', false, '0.1.0')
                """, site.toString());

        // WHEN: apply the TTL now instead of waiting for a background merge
        jdbc.execute("OPTIMIZE TABLE events PARTITION 202001 FINAL");

        // THEN
        assertThat(jdbc.queryForList("SELECT toString(local_date) FROM events WHERE site_id = ?", String.class, site.toString()))
                .as("remaining events").hasSize(1).doesNotContain("2020-01-15");
    }
}

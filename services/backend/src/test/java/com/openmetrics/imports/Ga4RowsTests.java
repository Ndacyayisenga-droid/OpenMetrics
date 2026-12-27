package com.openmetrics.imports;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.ingest.EventImports;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class Ga4RowsTests {

    /** A page view as BigQuery's JSON export writes it: INT64 values as strings, nested records. */
    static final String PAGE_VIEW = """
            {"event_date":"20260301","event_timestamp":"1772366400123456","event_name":"page_view",\
            "event_params":[\
            {"key":"page_location","value":{"string_value":"https://shop.example.com/pricing?ref=nav#top"}},\
            {"key":"page_referrer","value":{"string_value":"https://news.example.org/article"}},\
            {"key":"page_title","value":{"string_value":"Pricing"}},\
            {"key":"ga_session_id","value":{"int_value":"1772366000"}},\
            {"key":"engagement_time_msec","value":{"int_value":"100"}},\
            {"key":"plan_tier","value":{"string_value":"pro"}},\
            {"key":"cart_items","value":{"int_value":"3"}},\
            {"key":"discount","value":{"double_value":0.15}}],\
            "user_pseudo_id":"1234567890.1772366000",\
            "device":{"category":"mobile","operating_system":"iOS","operating_system_version":"iOS 17.4.1",\
            "web_info":{"browser":"Safari","browser_version":"17.4","hostname":"shop.example.com"}},\
            "geo":{"country":"Germany","region":"Bavaria","city":"Munich"},\
            "collected_traffic_source":{"manual_source":"newsletter","manual_medium":"email",\
            "manual_campaign_name":"spring sale"}}""";

    @Test
    void shouldMapAPageView() {
        // WHEN
        final ImportRows.Parsed parsed = Ga4Rows.parse(7, PAGE_VIEW);

        // THEN
        assertThat(parsed).isInstanceOf(ImportRows.Event.class);
        assertThat(parsed.row()).isEqualTo(7);
        final EventImports.Row row = ((ImportRows.Event) parsed).event();
        assertThat(row.name()).isEqualTo("pageview");
        assertThat(row.timestamp()).isEqualTo(Instant.parse("2026-03-01T12:00:00.123456Z"));
        assertThat(row.visitorKey()).isEqualTo("1234567890.1772366000");
        assertThat(row.url()).isEqualTo("https://shop.example.com/pricing?ref=nav&utm_source=newsletter"
                + "&utm_medium=email&utm_campaign=spring+sale");
        assertThat(row.referrer()).isEqualTo("https://news.example.org/article");
        assertThat(List.of(row.countryCode(), row.region(), row.city(), row.browser(), row.browserVersion(), row.os(),
                row.osVersion(), row.deviceType())).containsExactly("DE", "Bavaria", "Munich", "Safari", "17", "iOS",
                "17", "mobile");
        assertThat(row.revenueAmount()).isNull();
        // GA4's own parameters are not custom properties
        assertThat(row.properties().propertyNames()).containsExactlyInAnyOrder("page_title", "plan_tier",
                "cart_items", "discount");
        assertThat(row.properties().get("cart_items").asInt()).isEqualTo(3);
        assertThat(row.properties().get("discount").asDouble()).isEqualTo(0.15);
    }

    @Test
    void shouldKeepTheUtmParametersOfThePage() {
        // GIVEN
        final String line = PAGE_VIEW.replace("pricing?ref=nav#top", "pricing?utm_source=ads&utm_medium=cpc");

        // WHEN
        final EventImports.Row row = ((ImportRows.Event) Ga4Rows.parse(1, line)).event();

        // THEN
        assertThat(row.url()).isEqualTo("https://shop.example.com/pricing?utm_source=ads&utm_medium=cpc");
    }

    @Test
    void shouldMapAPurchaseWithItsRevenue() {
        // GIVEN
        final String line = """
                {"event_timestamp":1772366400000000,"event_name":"purchase","user_pseudo_id":"u1",\
                "event_params":[{"key":"currency","value":{"string_value":"eur"}},\
                {"key":"value","value":{"double_value":10.0}},\
                {"key":"transaction_id","value":{"string_value":"T-1"}}],\
                "ecommerce":{"purchase_revenue":49.123456,"transaction_id":"T-1"},\
                "geo":{"country":"(not set)","city":"(not set)"},\
                "device":{"category":"smart tv","operating_system":"Macintosh","operating_system_version":"Intel 10.15"}}""";

        // WHEN
        final EventImports.Row row = ((ImportRows.Event) Ga4Rows.parse(1, line)).event();

        // THEN purchase_revenue wins over value, cut to 4 decimal places
        assertThat(row.name()).isEqualTo("purchase");
        assertThat(row.revenueAmount()).isEqualTo("49.1235");
        assertThat(row.revenueCurrency()).isEqualTo("EUR");
        assertThat(row.url()).isNull();
        assertThat(List.of(row.countryCode(), row.city(), row.os(), row.osVersion(), row.deviceType()))
                .containsExactly("", "", "macOS", "10", "");
        assertThat(row.properties().propertyNames()).containsExactly("transaction_id");
    }

    @Test
    void shouldTakeTheValueParameterAsRevenueOfOtherEvents() {
        // GIVEN
        final String line = """
                {"event_timestamp":"1772366400000000","event_name":"generate_lead","user_pseudo_id":"u1",\
                "event_params":[{"key":"currency","value":{"string_value":"USD"}},\
                {"key":"value","value":{"int_value":"25"}}]}""";

        // WHEN
        final EventImports.Row row = ((ImportRows.Event) Ga4Rows.parse(1, line)).event();

        // THEN
        assertThat(row.revenueAmount()).isEqualTo("25");
        assertThat(row.revenueCurrency()).isEqualTo("USD");
        assertThat(row.properties()).isNull();
    }

    @Test
    void shouldSkipBookkeepingEventsAndEventsWithoutConsent() {
        assertThat(Ga4Rows.parse(1, PAGE_VIEW.replace("\"page_view\"", "\"session_start\"")))
                .isEqualTo(new ImportRows.Skipped(1));
        assertThat(Ga4Rows.parse(2, PAGE_VIEW.replace("\"user_pseudo_id\":\"1234567890.1772366000\"",
                "\"user_pseudo_id\":null"))).isEqualTo(new ImportRows.Skipped(2));
    }

    @Test
    void shouldReportBadLines() {
        assertThat(Ga4Rows.parse(1, "{not json")).isEqualTo(new ImportRows.Bad(1, null,
                "Not a JSON object; the file must have one event per line."));
        assertThat(Ga4Rows.parse(2, "[1, 2]")).isInstanceOf(ImportRows.Bad.class);
        assertThat(Ga4Rows.parse(3, "{\"event_timestamp\":\"1\"}")).isEqualTo(new ImportRows.Bad(3, "event_name",
                "Required."));
        assertThat(Ga4Rows.parse(4, "{\"event_name\":\"page_view\",\"event_timestamp\":\"soon\"}"))
                .isEqualTo(new ImportRows.Bad(4, "event_timestamp", "Required, in microseconds since 1970."));
    }

    @Test
    void shouldNumberLinesWithoutBlankOnes() throws IOException {
        // GIVEN
        final String file = PAGE_VIEW + "\r\n\n" + "{oops\n" + PAGE_VIEW;

        // WHEN
        final List<ImportRows.Parsed> rows = new ArrayList<>();
        new Ga4Rows().read(new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)), rows::add);

        // THEN
        assertThat(rows).extracting(ImportRows.Parsed::row).containsExactly(1L, 2L, 3L);
        assertThat(rows.get(0)).isInstanceOf(ImportRows.Event.class);
        assertThat(rows.get(1)).isInstanceOf(ImportRows.Bad.class);
        assertThat(rows.get(2)).isInstanceOf(ImportRows.Event.class);
    }
}

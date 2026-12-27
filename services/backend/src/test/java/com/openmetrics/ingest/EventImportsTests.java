package com.openmetrics.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class EventImportsTests {

    private static final UUID IMPORT = UUID.fromString("0193bc40-5e6f-7a8b-9c0d-1e2f3a4b5c6d");

    private static final UUID SITE = UUID.fromString("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01");

    private static final EventImports.Target TARGET = new EventImports.Target(IMPORT, SITE, "production",
            ZoneId.of("Europe/Berlin"), Set.of("shop.example.com"), "csv");

    private static final List<String> COLUMNS = Arrays.stream(EventImports.COLUMNS.split(","))
            .map(String::strip).toList();

    @Test
    void shouldMapARowLikeATrackedEvent() {
        // GIVEN a purchase late in the evening, UTC, which is the next day in Berlin
        final Instant time = Instant.parse("2026-03-01T23:30:00Z");
        final EventImports.Row row = row("purchase", "https://shop.example.com/cart?utm_source=news&utm_medium=email"
                + "&secret=1", "https://www.google.de/search?q=x", time, "19.99", "EUR",
                json("{\"plan\": \"pro\", \"seats\": 3, \"gift\": true, \"tags\": [\"a\"], \"note\": null}"));

        // WHEN
        final EventImports.Result result = EventImports.map(TARGET, row);

        // THEN
        assertThat(result).isInstanceOf(EventImports.Mapped.class);
        final EventImports.Mapped mapped = (EventImports.Mapped) result;
        assertThat(mapped.localDate()).isEqualTo(LocalDate.parse("2026-03-02"));
        final Map<String, Object> values = values(mapped);
        assertThat(values).containsEntry("site_id", SITE).containsEntry("environment", "production")
                .containsEntry("local_date", LocalDate.parse("2026-03-02")).containsEntry("timestamp", time)
                .containsEntry("received_at", time).containsEntry("name", "purchase")
                .containsEntry("hostname", "shop.example.com").containsEntry("pathname", "/cart")
                .containsEntry("referrer_host", "www.google.de").containsEntry("channel", "email")
                .containsEntry("utm_source", "news").containsEntry("utm_medium", "email")
                .containsEntry("country_code", "DE").containsEntry("region", "Berlin")
                .containsEntry("city", "Berlin").containsEntry("browser", "Firefox")
                .containsEntry("browser_version", "124").containsEntry("os", "Windows")
                .containsEntry("os_version", "11").containsEntry("device_type", "desktop")
                .containsEntry("revenue_amount", new BigDecimal("19.99")).containsEntry("revenue_currency", "EUR")
                .containsEntry("validation_status", "unvalidated").containsEntry("is_bot", false)
                .containsEntry("ingest_version", "import-csv").containsEntry("import_id", IMPORT);
        assertThat(values.get("props_string")).isEqualTo(Map.of("plan", "pro"));
        assertThat(values.get("props_number")).isEqualTo(Map.of("seats", 3.0));
        assertThat(values.get("props_bool")).isEqualTo(Map.of("gift", true));
        assertThat(values.get("props_array")).isEqualTo(Map.of("tags", List.of("a")));
        assertThat(values.get("props_null")).isEqualTo(List.of("note"));
        assertThat(values.get("event_id").toString()).matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab].*");
        assertThat(values).hasSize(COLUMNS.size());
    }

    @Test
    void shouldGiveAVisitorADifferentIdEachDay() {
        // GIVEN
        final Instant monday = Instant.parse("2026-03-02T10:00:00Z");

        // WHEN
        final Object first = values(map(row("signup", null, null, monday, null, null, null))).get("visitor_id");
        final Object later = values(map(row("signup", null, null, monday.plusSeconds(3600), null, null, null)))
                .get("visitor_id");
        final Object nextDay = values(map(row("signup", null, null, monday.plusSeconds(86_400), null, null, null)))
                .get("visitor_id");

        // THEN
        assertThat(first).isInstanceOf(BigInteger.class).isEqualTo(later).isNotEqualTo(nextDay);
    }

    @Test
    void shouldNotCountTheSitesOwnPagesAsReferrals() {
        // WHEN
        final Map<String, Object> values = values(map(row("pageview", "https://shop.example.com/b",
                "https://shop.example.com/a", Instant.parse("2026-03-02T10:00:00Z"), null, null, null)));

        // THEN
        assertThat(values).containsEntry("channel", "direct");
    }

    @Test
    void shouldRefuseWhatTrackingRefuses() {
        final Instant time = Instant.parse("2026-03-02T10:00:00Z");
        assertRefused(row("page view", "https://a.example.com/", null, time, null, null, null), "name");
        assertRefused(row("pageview", null, null, time, null, null, null), "url");
        assertRefused(row("pageview", "ftp://a.example.com/", null, time, null, null, null), "url");
        assertRefused(row("purchase", null, null, time, "19.99999", "EUR", null), "revenue_amount");
        assertRefused(row("purchase", null, null, time, "19.99", "euro", null), "revenue_currency");
        assertRefused(row("purchase", null, null, time, "19.99", null, null), "revenue_currency");
        assertRefused(row("signup", null, null, time, null, null, json("{\"bad-name\": 1}")), "properties");
        assertRefused(new EventImports.Row("signup", null, null, time, " ", null, null, null, "", "", "", "", "", "",
                "", ""), "visitor_id");
        assertRefused(new EventImports.Row("signup", null, null, time, "v", null, null, null, "Germany", "", "", "",
                "", "", "", ""), "country_code");
        assertRefused(new EventImports.Row("signup", null, null, time, "v", null, null, null, "", "", "", "", "", "",
                "", "phone"), "device_type");
    }

    @Test
    void shouldNormaliseCaseAndDropVersionsThatAreNotMajorNumbers() {
        // WHEN
        final Map<String, Object> values = values(map(new EventImports.Row("signup", null, null,
                Instant.parse("2026-03-02T10:00:00Z"), "v", null, null, null, "de", "", "", "Chrome", "120.0.1",
                "macOS", "14", "Mobile")));

        // THEN
        assertThat(values).containsEntry("country_code", "DE").containsEntry("device_type", "mobile")
                .containsEntry("browser_version", "").containsEntry("os_version", "14");
    }

    private static void assertRefused(final EventImports.Row row, final String field) {
        final EventImports.Result result = EventImports.map(TARGET, row);
        assertThat(result).as("%s", row).isInstanceOf(EventImports.Refused.class);
        assertThat(((EventImports.Refused) result).field()).as("%s", row).isEqualTo(field);
        assertThat(((EventImports.Refused) result).message()).isNotBlank();
    }

    private static EventImports.Mapped map(final EventImports.Row row) {
        return (EventImports.Mapped) EventImports.map(TARGET, row);
    }

    private static Map<String, Object> values(final EventImports.Mapped mapped) {
        final Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < COLUMNS.size(); i++) {
            values.put(COLUMNS.get(i), mapped.values()[i]);
        }
        return values;
    }

    private static EventImports.Row row(final String name, final @Nullable String url, final @Nullable String referrer,
            final Instant time, final @Nullable String amount, final @Nullable String currency,
            final @Nullable JsonNode properties) {
        return new EventImports.Row(name, url, referrer, time, "visitor-1", amount, currency, properties, "DE",
                "Berlin", "Berlin", "Firefox", "124", "Windows", "11", "desktop");
    }

    private static JsonNode json(final String text) {
        return JsonMapper.builder().build().readTree(text);
    }
}

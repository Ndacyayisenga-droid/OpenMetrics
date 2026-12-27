package com.openmetrics.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.ingest.EventImports;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvRowsTests {

    @Test
    void shouldReadEveryColumnInAnyOrder() throws IOException {
        // GIVEN
        final String csv = "﻿name,timestamp,visitor_id,url,referrer,country_code,region,city,browser,"
                + "browser_version,os,os_version,device_type,revenue_amount,revenue_currency,properties\r\n"
                + "purchase,2026-03-01T12:30:00+01:00,v-1,https://shop.example.com/cart?utm_source=news,"
                + "https://www.google.com/,DE,Bavaria,Munich,Firefox,124,Windows,11,desktop,19.99,EUR,"
                + "\"{\"\"plan\"\": \"\"pro, annual\"\", \"\"seats\"\": 3}\"\r\n";

        // WHEN
        final List<ImportRows.Parsed> rows = read(csv);

        // THEN
        assertThat(rows).hasSize(1);
        final EventImports.Row row = ((ImportRows.Event) rows.getFirst()).event();
        assertThat(row.name()).isEqualTo("purchase");
        assertThat(row.timestamp()).isEqualTo(Instant.parse("2026-03-01T11:30:00Z"));
        assertThat(row.visitorKey()).isEqualTo("v-1");
        assertThat(row.url()).isEqualTo("https://shop.example.com/cart?utm_source=news");
        assertThat(row.referrer()).isEqualTo("https://www.google.com/");
        assertThat(List.of(row.countryCode(), row.region(), row.city(), row.browser(), row.browserVersion(), row.os(),
                row.osVersion(), row.deviceType())).containsExactly("DE", "Bavaria", "Munich", "Firefox", "124",
                "Windows", "11", "desktop");
        assertThat(row.revenueAmount()).isEqualTo("19.99");
        assertThat(row.revenueCurrency()).isEqualTo("EUR");
        assertThat(row.properties().get("plan").asString()).isEqualTo("pro, annual");
        assertThat(row.properties().get("seats").asInt()).isEqualTo(3);
    }

    @Test
    void shouldReadQuotedLineBreaksAndOnlyTheRequiredColumns() throws IOException {
        // GIVEN
        final String csv = "timestamp,name,visitor_id\n"
                + "2026-03-01T00:00:00Z,signup,\"a\nb\"\n"
                + "\n"
                + "2026-03-02T00:00:00Z,\"say \"\"hi\"\"\",c";

        // WHEN
        final List<ImportRows.Parsed> rows = read(csv);

        // THEN blank lines are not rows, and the last line needs no line break
        assertThat(rows).extracting(ImportRows.Parsed::row).containsExactly(1L, 2L);
        assertThat(((ImportRows.Event) rows.get(0)).event().visitorKey()).isEqualTo("a\nb");
        assertThat(((ImportRows.Event) rows.get(1)).event().name()).isEqualTo("say \"hi\"");
        assertThat(((ImportRows.Event) rows.get(1)).event().url()).isNull();
        assertThat(((ImportRows.Event) rows.get(1)).event().properties()).isNull();
    }

    @Test
    void shouldReportBadRowsWithTheirNumberAndField() throws IOException {
        // GIVEN
        final String csv = "timestamp,name,visitor_id,properties\n"
                + "2026-03-01,pageview,a,\n"
                + ",pageview,a,\n"
                + "2026-03-01T00:00:00Z,,a,\n"
                + "2026-03-01T00:00:00Z,signup,a,[1]\n"
                + "2026-03-01T00:00:00Z,signup,a,{nope\n"
                + "2026-03-01T00:00:00Z,signup\n"
                + "2026-03-01T00:00:00Z,signup,a,\n";

        // WHEN
        final List<ImportRows.Parsed> rows = read(csv);

        // THEN
        assertThat(rows).hasSize(7);
        assertBad(rows.get(0), 1, "timestamp", "Not a date and time with an offset");
        assertBad(rows.get(1), 2, "timestamp", "Required.");
        assertBad(rows.get(2), 3, "name", "Required.");
        assertBad(rows.get(3), 4, "properties", "Must be a JSON object.");
        assertBad(rows.get(4), 5, "properties", "Not JSON.");
        assertBad(rows.get(5), 6, null, "Has 2 fields; the header has 4.");
        assertThat(rows.get(6)).isInstanceOf(ImportRows.Event.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "timestamp,name", "timestamp,name,visitor_id,event", "timestamp,name,visitor_id,name",
        "timestamp,name,visitor_id\n2026-03-01T00:00:00Z,\"open,a"})
    void shouldRefuseAFileWhoseHeaderOrQuotingIsWrong(final String csv) {
        assertThatThrownBy(() -> read(csv)).isInstanceOf(ImportRows.UnreadableFileException.class);
    }

    @Test
    void shouldNameTheUnknownColumn() {
        assertThatThrownBy(() -> read("timestamp,name,visitor_id,pathname\n"))
                .isInstanceOf(ImportRows.UnreadableFileException.class)
                .hasMessageStartingWith("Unknown column \"pathname\".");
    }

    @Test
    void shouldRefuseTextThatIsNotUtf8() {
        // GIVEN Latin-1 bytes
        final byte[] latin1 = "timestamp,name,visitor_id\n2026-03-01T00:00:00Z,Köln,a\n"
                .getBytes(StandardCharsets.ISO_8859_1);

        // THEN
        assertThatThrownBy(() -> new CsvRows().read(new ByteArrayInputStream(latin1), row -> { }))
                .isInstanceOf(ImportRows.UnreadableFileException.class).hasMessage("The file is not UTF-8 text.");
    }

    private static void assertBad(final ImportRows.Parsed parsed, final long row, final String field,
            final String message) {
        assertThat(parsed).isInstanceOf(ImportRows.Bad.class);
        final ImportRows.Bad bad = (ImportRows.Bad) parsed;
        assertThat(bad.row()).isEqualTo(row);
        assertThat(bad.field()).isEqualTo(field);
        assertThat(bad.message()).startsWith(message);
    }

    private static List<ImportRows.Parsed> read(final String csv) throws IOException {
        final List<ImportRows.Parsed> rows = new ArrayList<>();
        new CsvRows().read(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), rows::add);
        return rows;
    }
}

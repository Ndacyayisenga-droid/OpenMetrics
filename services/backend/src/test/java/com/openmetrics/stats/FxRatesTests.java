package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Reading the ECB's files of reference rates; {@code FxRatesIntegrationTests} loads them into ClickHouse. */
class FxRatesTests {

    @Test
    void shouldReadEveryRateOfTheEcbsFiles() throws IOException {
        // WHEN
        final List<FxRates.Rate> recent;
        try (InputStream file = resource("recent.xml")) {
            recent = FxRates.parse(file);
        }
        final List<FxRates.Rate> history;
        try (InputStream file = resource("history.xml")) {
            history = FxRates.parse(file);
        }

        // THEN
        assertThat(recent).as("the 90-day file, on one line per day").containsExactly(
                rate("2026-12-24", "USD", "1.069500"), rate("2026-12-24", "JPY", "173.210000"),
                rate("2026-12-24", "CZK", "24.493000"), rate("2026-12-23", "USD", "1.070100"),
                rate("2026-12-23", "JPY", "172.900000"), rate("2026-12-23", "CZK", "24.500000"));
        assertThat(history).as("the history file, indented and with single quotes").containsExactly(
                rate("2026-12-24", "USD", "1.069500"), rate("2026-12-24", "JPY", "173.210000"),
                rate("1999-01-04", "USD", "1.178900"), rate("1999-01-04", "JPY", "133.730000"));
    }

    @Test
    void shouldRoundRatesToSixDecimalPlaces() {
        assertThat(FxRates.parse(xml("<Cube currency=\"IDR\" rate=\"17450.1234565\"/>")))
                .as("rates").containsExactly(rate("2026-12-24", "IDR", "17450.123456"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "<Cube currency=\"usd\" rate=\"1.07\"/>",
            "<Cube currency=\"EUR\" rate=\"1\"/>",
            "<Cube currency=\"USD\" rate=\"0\"/>",
            "<Cube currency=\"USD\" rate=\"-1.07\"/>",
            "<Cube currency=\"USD\" rate=\"one\"/>",
            "<Cube currency=\"USD\" rate=\"1000000000000\"/>",
            "<Cube currency=\"USD\" rate=\"1.07\">"})
    void shouldRejectAFileWithAnInvalidRate(final String rate) {
        assertThatThrownBy(() -> FxRates.parse(xml(rate))).as(rate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectARateOutsideADayAndAFileWithoutRates() {
        assertThatThrownBy(() -> FxRates.parse(stream("<Cube><Cube currency=\"USD\" rate=\"1.07\"/></Cube>")))
                .as("a rate without a day").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FxRates.parse(stream("<Cube><Cube time=\"2026-12-24\"/></Cube>")))
                .as("no rates").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FxRates.parse(stream("<Cube><Cube time=\"24.12.2026\"/></Cube>")))
                .as("an invalid date").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldNotReadDocumentTypesOrExternalEntities() {
        // GIVEN
        final String file = "<?xml version=\"1.0\"?><!DOCTYPE Cube [<!ENTITY rate SYSTEM \"file:///etc/hostname\">]>"
                + "<Cube><Cube time=\"2026-12-24\"><Cube currency=\"USD\" rate=\"&rate;\"/></Cube></Cube>";

        // THEN
        assertThatThrownBy(() -> FxRates.parse(stream(file))).as("a file with a DTD")
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static InputStream xml(final String rate) {
        return stream("<Cube><Cube time=\"2026-12-24\">" + rate + "</Cube></Cube>");
    }

    private static InputStream stream(final String xml) {
        return new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static InputStream resource(final String name) {
        return Objects.requireNonNull(FxRatesTests.class.getResourceAsStream("/fx-rates/" + name), name);
    }

    private static FxRates.Rate rate(final String date, final String currency, final String rate) {
        return new FxRates.Rate(LocalDate.parse(date), currency, new BigDecimal(rate));
    }
}

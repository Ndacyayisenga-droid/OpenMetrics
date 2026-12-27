package com.openmetrics.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The criteria of data deletions and the ClickHouse literals their conditions are built from. */
class DataCriteriaTests {

    private static final UUID SITE = UUID.fromString("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01");

    private static final Instant REQUESTED = Instant.parse("2026-12-27T10:15:30.123456Z");

    private static final String COMMON = "site_id = toUUID('0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01')"
            + " AND received_at <= toDateTime64('2026-12-27 10:15:30.123', 3, 'UTC')";

    @Nested
    class Literals {

        @ParameterizedTest
        @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "plain|'plain'",
            "it's|'it\\'s'",
            "back\\slash|'back\\\\slash'",
            "\\'|'\\\\\\''",
            "x' OR 1 = 1 --|'x\\' OR 1 = 1 --'"
        })
        void shouldEscapeQuotesAndBackslashes(final String value, final String literal) {
            assertThat(ClickHouseLiterals.string(value)).isEqualTo(literal);
        }

        @Test
        void shouldWriteDatesUuidsAndMillisecondTimestamps() {
            assertThat(ClickHouseLiterals.date(LocalDate.parse("2026-12-10"))).isEqualTo("toDate('2026-12-10')");
            assertThat(ClickHouseLiterals.uuid(SITE)).isEqualTo("toUUID('" + SITE + "')");
            assertThat(ClickHouseLiterals.timestamp(REQUESTED))
                    .isEqualTo("toDateTime64('2026-12-27 10:15:30.123', 3, 'UTC')");
        }
    }

    @Nested
    class Conditions {

        @Test
        void shouldMatchEveryGivenCriterionOfTheEvents() {
            // GIVEN
            final DataCriteria criteria = new DataCriteria("staging", LocalDate.parse("2026-12-10"),
                    LocalDate.parse("2026-12-11"), "signup", "cart.coupon", "it's");

            // THEN
            assertThat(criteria.eventsCondition(SITE, REQUESTED)).isEqualTo(COMMON
                    + " AND environment = 'staging' AND local_date >= toDate('2026-12-10')"
                    + " AND local_date <= toDate('2026-12-11') AND name = 'signup'"
                    + " AND (props_string['cart.coupon'] = 'it\\'s' OR has(props_array['cart.coupon'], 'it\\'s'))");
        }

        @Test
        void shouldMatchNumbersAndBooleansInTheirMaps() {
            assertThat(new DataCriteria(null, null, null, null, "total", "-49.9e2").eventsCondition(SITE, REQUESTED))
                    .isEqualTo(COMMON + " AND (props_string['total'] = '-49.9e2'"
                            + " OR has(props_array['total'], '-49.9e2')"
                            + " OR (mapContains(props_number, 'total') AND props_number['total'] = toFloat64('-49.9e2')))");
            assertThat(new DataCriteria(null, null, null, null, "paid", "true").eventsCondition(SITE, REQUESTED))
                    .endsWith(" OR (mapContains(props_bool, 'paid') AND props_bool['paid'] = true))");
            assertThat(new DataCriteria(null, null, null, null, "total", "49.9 OR 1").eventsCondition(SITE, REQUESTED))
                    .doesNotContain("props_number");
            assertThat(new DataCriteria(null, null, null, null, "paid", "TRUE").eventsCondition(SITE, REQUESTED))
                    .doesNotContain("props_bool");
        }

        @Test
        void shouldMatchDiagnosticsByTheirReceiptWithADaysMarginAndIgnoreProperties() {
            // GIVEN
            final DataCriteria criteria = new DataCriteria(null, LocalDate.parse("2026-12-10"),
                    LocalDate.parse("2026-12-11"), "signup", "email", "a@example.com");

            // THEN
            assertThat(criteria.diagnosticsCondition(SITE, REQUESTED)).isEqualTo(COMMON
                    + " AND toDate(received_at) >= toDate('2026-12-09') AND toDate(received_at) <= toDate('2026-12-12')"
                    + " AND event_name = 'signup'");
        }

        @Test
        void shouldRefuseToMatchACriterionWhoseValueWasCleared() {
            assertThatThrownBy(() -> new DataCriteria(null, null, null, null, "email", null)
                    .eventsCondition(SITE, REQUESTED)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void shouldRefuseCriteriaWithoutACriterionReversedDatesOrAValueWithoutAPath() {
        assertThatThrownBy(() -> new DataCriteria(null, null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DataCriteria(null, LocalDate.parse("2026-12-11"), LocalDate.parse("2026-12-10"),
                null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DataCriteria("production", null, null, null, null, "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldAllowAnOpenRange() {
        assertThat(new DataCriteria(null, null, LocalDate.parse("2026-12-11"), null, null, null)
                .eventsCondition(SITE, REQUESTED)).isEqualTo(COMMON + " AND local_date <= toDate('2026-12-11')");
    }
}

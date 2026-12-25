package com.openmetrics.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.diagnostics.DataQualityReport.Code;
import com.openmetrics.diagnostics.DataQualityReport.Counts;
import com.openmetrics.diagnostics.DataQualityReport.Row;
import com.openmetrics.diagnostics.DataQualityRepository.Diagnosed;
import com.openmetrics.diagnostics.DataQualityRepository.Stored;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DataQualityReportTests {

    @Nested
    class Events {

        @Test
        void shouldMergeStoredEventsAndDiagnosticsByName() {
            // GIVEN
            final List<Stored> stored = List.of(new Stored("signup", 40, 2), new Stored("pageview", 900, 5));
            final List<Diagnosed> diagnosed = List.of(new Diagnosed("signup", "rejected", "schema_violation", 7),
                    new Diagnosed("signup", "warned", "personal_data_suspected", 3),
                    new Diagnosed("signup", "rejected", "invalid_event_id", 1));

            // WHEN
            final DataQualityReport report = DataQualityReport.of(stored, diagnosed);

            // THEN
            assertThat(report.events()).containsExactly(new Row("signup", new Counts(40, 3, 8, 2)),
                    new Row("pageview", new Counts(900, 0, 0, 5)));
        }

        @Test
        void shouldListRejectedEventsWithoutAStringNameUnderNull() {
            // WHEN
            final DataQualityReport report = DataQualityReport.of(List.of(),
                    List.of(new Diagnosed(null, "rejected", "invalid_event_name", 4)));

            // THEN
            assertThat(report.events()).containsExactly(new Row(null, new Counts(0, 0, 4, 0)));
        }

        @Test
        void shouldSortByProblemsThenStoredEventsThenName() {
            // GIVEN
            final List<Stored> stored = List.of(new Stored("a", 10, 0), new Stored("b", 50, 0),
                    new Stored("c", 1, 3), new Stored("d", 10, 0), new Stored("e", 5, 1));
            final List<Diagnosed> diagnosed = List.of(new Diagnosed("e", "warned", "value_truncated", 2),
                    new Diagnosed(null, "rejected", "invalid_event_name", 1),
                    new Diagnosed("f", "rejected", "schema_violation", 1));

            // WHEN
            final List<String> names = DataQualityReport.of(stored, diagnosed).events().stream()
                    .map(row -> row.eventName() == null ? "(null)" : row.eventName()).toList();

            // THEN: e and c have 3 problems (e more stored), f and null 1 (names first), then b, a, d by stored
            assertThat(names).containsExactly("e", "c", "f", "(null)", "b", "a", "d");
        }

        @Test
        void shouldListAtMost500NamesButCountThemAllInTheTotals() {
            // GIVEN
            final List<Stored> stored = new ArrayList<>(IntStream.range(0, 502)
                    .mapToObj(i -> new Stored("event_%03d".formatted(i), 1, 0)).toList());

            // WHEN
            final DataQualityReport report = DataQualityReport.of(stored, List.of());

            // THEN
            assertThat(report.events()).hasSize(DataQualityReport.MAX_EVENTS);
            assertThat(report.events().getLast().eventName()).isEqualTo("event_499");
            assertThat(report.totals()).isEqualTo(new Counts(502, 0, 0, 0));
        }

        @Test
        void shouldBeEmptyWithoutEvents() {
            // WHEN
            final DataQualityReport report = DataQualityReport.of(List.of(), List.of());

            // THEN
            assertThat(report.events()).isEmpty();
            assertThat(report.codes()).isEmpty();
            assertThat(report.totals()).isEqualTo(Counts.ZERO);
        }
    }

    @Nested
    class Totals {

        @Test
        void shouldAddUpEveryCount() {
            // WHEN
            final DataQualityReport report = DataQualityReport.of(
                    List.of(new Stored("signup", 40, 2), new Stored("pageview", 900, 5)),
                    List.of(new Diagnosed("signup", "rejected", "schema_violation", 7),
                            new Diagnosed("search", "warned", "value_truncated", 3),
                            new Diagnosed(null, "rejected", "invalid_event_name", 1)));

            // THEN
            assertThat(report.totals()).isEqualTo(new Counts(940, 3, 8, 7));
        }
    }

    @Nested
    class Codes {

        @Test
        void shouldCountEachOutcomeAndCodeOverAllNamesMostFirst() {
            // GIVEN
            final List<Diagnosed> diagnosed = List.of(new Diagnosed("signup", "rejected", "schema_violation", 2),
                    new Diagnosed("purchase", "rejected", "schema_violation", 3),
                    new Diagnosed("signup", "warned", "schema_violation", 1),
                    new Diagnosed("search", "warned", "personal_data_suspected", 5),
                    new Diagnosed(null, "rejected", "invalid_event_name", 1));

            // WHEN
            final List<Code> codes = DataQualityReport.of(List.of(), diagnosed).codes();

            // THEN: ties by outcome (rejected first, though its code sorts after), then code
            assertThat(codes).containsExactly(new Code("rejected", "schema_violation", 5),
                    new Code("warned", "personal_data_suspected", 5), new Code("rejected", "invalid_event_name", 1),
                    new Code("warned", "schema_violation", 1));
        }
    }
}

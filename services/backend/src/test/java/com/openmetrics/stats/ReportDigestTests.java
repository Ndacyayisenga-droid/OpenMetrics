package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.openmetrics.SchedulePeriods;
import com.openmetrics.mail.Language;
import com.openmetrics.stats.ReportScheduleRepository.ScheduledReport;
import com.openmetrics.stats.ReportScheduleRepository.StoredSchedule;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The text of scheduled report emails (feature A18): values, changes, periods and links. */
class ReportDigestTests {

    @Nested
    class Values {

        @ParameterizedTest
        @CsvSource({"VISITORS, 1234567, '1,234,567'", "PAGEVIEWS, 0, 0", "BOUNCE_RATE, 0.4125, 41.3%",
                "BOUNCE_RATE, 1, 100.0%", "VISIT_DURATION, 45, 45s", "VISIT_DURATION, 83, 1m 23s",
                "VISIT_DURATION, 3600, 60m 0s", "VIEWS_PER_VISIT, 2.46, 2.5", "AVERAGE_DAILY_VISITORS, 12, 12.0"})
        void shouldFormatEachMetric(final Metric metric, final String value, final String expected) {
            // WHEN
            final String formatted = ReportDigest.format(metric, new BigDecimal(value));

            // THEN
            assertThat(formatted).as("%s of %s", metric, value).isEqualTo(expected);
        }

        @Test
        void shouldShowADashWithoutAValue() {
            assertThat(ReportDigest.format(Metric.BOUNCE_RATE, null)).isEqualTo("-");
        }

        @Test
        void shouldNameEveryMetric() {
            for (final Metric metric : Metric.values()) {
                assertThat(ReportDigest.label(metric)).as("label of %s", metric).isNotBlank();
            }
        }
    }

    @Nested
    class Changes {

        @ParameterizedTest
        @CsvSource({"VISITORS, 150, 100, +50%", "VISITORS, 50, 100, -50%", "VISITORS, 100, 100, ±0%",
                "VISITORS, 1, 3, -67%", "VISIT_DURATION, 90, 60, +50%", "BOUNCE_RATE, 0.45, 0.4, +5.0 points",
                "BOUNCE_RATE, 0.4, 0.45, -5.0 points", "BOUNCE_RATE, 0.4, 0.4, ±0.0 points"})
        void shouldGiveTheChangeOnThePreviousPeriod(final Metric metric, final String now, final String before,
                final String expected) {
            assertThat(ReportDigest.change(metric, new BigDecimal(now), new BigDecimal(before)))
                    .as("%s from %s to %s", metric, before, now).isEqualTo(expected);
        }

        @Test
        void shouldGiveNoChangeFromNothing() {
            assertThat(ReportDigest.change(Metric.VISITORS, 5L, 0L)).as("from zero").isEmpty();
            assertThat(ReportDigest.change(Metric.BOUNCE_RATE, new BigDecimal("0.5"), null)).as("from no value")
                    .isEmpty();
            assertThat(ReportDigest.change(Metric.BOUNCE_RATE, null, new BigDecimal("0.5"))).as("to no value")
                    .isEmpty();
        }
    }

    @Nested
    class Schedules {

        @Test
        void shouldNameAPeriodByItsDays() {
            assertThat(ReportScheduling.period(new SchedulePeriods.Period(LocalDate.of(2027, 1, 4),
                    LocalDate.of(2027, 1, 10)))).isEqualTo("4 January 2027 to 10 January 2027");
            assertThat(ReportScheduling.period(new SchedulePeriods.Period(LocalDate.of(2027, 3, 1),
                    LocalDate.of(2027, 3, 1)))).isEqualTo("1 March 2027");
        }

        @Test
        void shouldLinkToTheTabOrTheCustomReport() {
            // GIVEN
            final UUID site = UUID.fromString("0193b9f0-1a2b-7c3d-8e4f-5a6b7c8d9e01");
            final UUID report = UUID.fromString("0193ba60-1c2d-7e3f-8a4b-5c6d7e8f9a0b");

            // THEN
            assertThat(ReportScheduling.reportPath(schedule(site, new ScheduledReport("locations", null))))
                    .isEqualTo("/reports?site=" + site + "&tab=locations");
            assertThat(ReportScheduling.reportPath(schedule(site, new ScheduledReport(null, report))))
                    .isEqualTo("/reports?site=" + site + "&tab=custom&report=" + report);
        }

        @Test
        void shouldSayHowOftenAndCompareWithThePreviousPeriod() {
            assertThat(ReportSchedules.every("daily")).isEqualTo("every day");
            assertThat(ReportSchedules.every("weekly")).isEqualTo("every week");
            assertThat(ReportSchedules.every("monthly")).isEqualTo("every month");
            assertThatIllegalArgumentException().isThrownBy(() -> ReportDigest.unit("yearly"));
        }

        @Test
        void shouldMakeLongRandomTokensAndHashThem() {
            // WHEN
            final String token = ReportSchedules.token();

            // THEN
            assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+").isNotEqualTo(ReportSchedules.token());
            assertThat(ReportSchedules.hash(token)).hasSize(32).isEqualTo(ReportSchedules.hash(token))
                    .isNotEqualTo(ReportSchedules.hash(ReportSchedules.token()));
        }

        @Test
        void shouldRequireExactlyOneReport() {
            assertThatIllegalArgumentException().isThrownBy(() -> new ScheduledReport(null, null));
            assertThatIllegalArgumentException().isThrownBy(() -> new ScheduledReport("overview", UUID.randomUUID()));
        }

        @Test
        void shouldNameEveryStandardReportOfTheContract() {
            for (final com.openmetrics.api.model.StandardReport standard
                    : com.openmetrics.api.model.StandardReport.values()) {
                assertThat(BuiltInReport.parse(standard.getValue()).apiName()).isEqualTo(standard.getValue());
            }
            assertThat(BuiltInReport.values()).hasSameSizeAs(com.openmetrics.api.model.StandardReport.values());
        }

        private static StoredSchedule schedule(final UUID site, final ScheduledReport report) {
            return new StoredSchedule(UUID.randomUUID(), site, report, "Report", "weekly", Instant.EPOCH, null, null,
                    null, Instant.EPOCH, Instant.EPOCH, List.of());
        }
    }

    @Nested
    class Settings {

        @Test
        void shouldLinkIntoTheWebAppWithoutADoubleSlash() {
            final ReportScheduleProperties properties = new ReportScheduleProperties(
                    URI.create("https://app.example.com/"), Duration.ofDays(14));
            assertThat(properties.link("/emails/confirm#token=a"))
                    .isEqualTo("https://app.example.com/emails/confirm#token=a");
        }

        @Test
        void shouldRefuseAnAddressThatIsNotHttpAndANonPositiveValidity() {
            assertThatIllegalArgumentException().isThrownBy(() -> new ReportScheduleProperties(
                    URI.create("ftp://app.example.com"), Duration.ofDays(1)));
            assertThatIllegalArgumentException().isThrownBy(() -> new ReportScheduleProperties(
                    URI.create("/relative"), Duration.ofDays(1)));
            assertThatIllegalArgumentException().isThrownBy(() -> new ReportScheduleProperties(
                    URI.create("https://app.example.com"), Duration.ZERO));
        }
    }

    @Nested
    class InGerman {

        @ParameterizedTest
        @CsvSource({"VISITORS, 1234567, 1.234.567", "BOUNCE_RATE, 0.4125, '41,3\u00a0%'",
                "VISIT_DURATION, 45, 45\u00a0s", "VISIT_DURATION, 83, 1\u00a0min 23\u00a0s",
                "VIEWS_PER_VISIT, 2.46, '2,5'", "AVERAGE_DAILY_VISITORS, 12, '12,0'"})
        void shouldFormatValuesTheGermanWay(final Metric metric, final String value, final String expected) {
            assertThat(ReportDigest.format(metric, new BigDecimal(value), Language.DE)).isEqualTo(expected);
        }

        @Test
        void shouldNameMetricsChangesAndPeriodsInGerman() {
            assertThat(ReportDigest.label(Metric.BOUNCE_RATE, Language.DE)).isEqualTo("Absprungrate");
            assertThat(ReportDigest.change(Metric.VISITORS, 120L, 100L, Language.DE)).isEqualTo("+20\u00a0%");
            assertThat(ReportDigest.change(Metric.BOUNCE_RATE, new BigDecimal("0.45"), new BigDecimal("0.4"),
                    Language.DE)).isEqualTo("+5,0 Prozentpunkte");
            assertThat(ReportDigest.every("weekly", Language.DE)).isEqualTo("wöchentlich");
            assertThat(ReportDigest.compared("monthly", Language.DE)).isEqualTo("dem Vormonat");
            assertThat(ReportScheduling.period(new SchedulePeriods.Period(LocalDate.of(2027, 3, 1),
                    LocalDate.of(2027, 3, 7)), Language.DE)).isEqualTo("1. März 2027 bis 7. März 2027");
        }

        @Test
        void shouldKeepTheEnglishText() {
            assertThat(ReportDigest.compared("weekly", Language.EN)).isEqualTo("the previous week");
            assertThat(ReportDigest.every("daily", Language.EN)).isEqualTo("every day");
            assertThat(ReportScheduling.period(new SchedulePeriods.Period(LocalDate.of(2027, 3, 1),
                    LocalDate.of(2027, 3, 7)))).isEqualTo("1 March 2027 to 7 March 2027");
        }
    }
}

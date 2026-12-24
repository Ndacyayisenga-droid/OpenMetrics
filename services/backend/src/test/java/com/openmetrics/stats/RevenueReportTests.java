package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The conversion of revenue into the reporting currency; the golden dataset covers a whole report end to end. */
class RevenueReportTests {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 14);

    @Test
    void shouldReportZerosForEveryDayWithoutRevenue() {
        // WHEN
        final RevenueReport.Report report = RevenueReport.of(List.of(), "EUR", DAY, DAY.plusDays(2));

        // THEN
        assertThat(report.total()).as("total").isEqualTo(amounts("0.00", "0.00", "0.00"));
        assertThat(report.days()).as("every day of the range").containsOnlyKeys(DAY, DAY.plusDays(1), DAY.plusDays(2));
        assertThat(report.days().get(DAY)).as("a day").isEqualTo(amounts("0.00", "0.00", "0.00"));
        assertThat(report.rates()).as("no rates used").isNull();
        assertThat(report.currencies()).as("no currencies").isEmpty();
    }

    @Test
    void shouldNotConvertNorReportRatesForAmountsInTheReportingCurrency() {
        // GIVEN: a rate is there, but not needed
        final List<RevenueReport.Row> rows = List.of(row("USD", false, "12.3456", 2, "1.2", DAY, "1.2", DAY));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "USD", DAY, DAY);

        // THEN
        assertThat(report.total()).as("rounded to cents").isEqualTo(amounts("12.35", "0.00", "12.35"));
        assertThat(report.rates()).as("no rates used").isNull();
        assertThat(report.currencies().getFirst().amounts()).as("exact amounts")
                .isEqualTo(amounts("12.3456", "0.00", "12.3456"));
    }

    @Test
    void shouldConvertBetweenTwoCurrenciesThroughTheEuro() {
        // GIVEN: 1 EUR = 1.25 USD = 0.8 GBP, so 10 GBP = 15.625 USD
        final List<RevenueReport.Row> rows = List.of(row("GBP", false, "10", 1, "0.8", DAY.minusDays(1), "1.25",
                DAY.minusDays(2)));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "USD", DAY, DAY);

        // THEN
        assertThat(report.total().gross()).as("gross, rounded half to even").isEqualByComparingTo("15.62");
        assertThat(report.rates()).as("rates used").isEqualTo(new RevenueReport.RatesUsed(DAY.minusDays(2),
                DAY.minusDays(1)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(nullValues = "null", value = {
            "a rate 7 days old is used, 7, 1, 0",
            "a rate 8 days old is not, 8, 0, 1",
            "a missing rate, null, 0, 1"})
    void shouldLeaveOutAmountsWithoutARecentRate(final String description, final @Nullable Integer age,
            final int converted, final int unconverted) {
        // GIVEN
        final List<RevenueReport.Row> rows = List.of(row("USD", false, "125", 1, age == null ? null : "1.25",
                age == null ? null : DAY.minusDays(age), null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "EUR", DAY, DAY);

        // THEN
        assertThat(report.total().gross()).as("gross").isEqualByComparingTo(converted == 1 ? "100" : "0");
        assertThat(report.currencies().getFirst().unconvertedEvents()).as("unconverted events").isEqualTo(unconverted);
        assertThat(report.revenueEvents()).as("revenue events, converted or not").isEqualTo(1);
    }

    @Test
    void shouldLeaveOutAmountsWithARateThatIsNotPositive() {
        // GIVEN: a rate of zero, which would divide by zero
        final List<RevenueReport.Row> rows = List.of(row("USD", false, "125", 1, "0", DAY, null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "EUR", DAY, DAY);

        // THEN
        assertThat(report.total()).as("total").isEqualTo(amounts("0.00", "0.00", "0.00"));
        assertThat(report.currencies().getFirst().unconvertedEvents()).as("unconverted events").isEqualTo(1);
    }

    @Test
    void shouldLeaveOutAmountsWhenTheReportingCurrencyHasNoRate() {
        // GIVEN
        final List<RevenueReport.Row> rows = List.of(row("EUR", false, "100", 3, null, null, null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "USD", DAY, DAY);

        // THEN
        assertThat(report.total().gross()).as("gross").isEqualByComparingTo("0");
        assertThat(report.currencies().getFirst().unconvertedEvents()).as("unconverted events").isEqualTo(3);
    }

    @Test
    void shouldRoundGrossAndRefundsSoThatNetIsTheirDifference() {
        // GIVEN: 1 EUR = 3 PLN, so 1 PLN = 0.3333 EUR each
        final List<RevenueReport.Row> rows = List.of(
                row(DAY, "PLN", false, "1", 1, "3", DAY, null, null),
                row(DAY.plusDays(1), "PLN", false, "1", 1, "3", DAY, null, null),
                row(DAY.plusDays(1), "PLN", true, "0.5", 1, "3", DAY, null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "EUR", DAY, DAY.plusDays(1));

        // THEN
        assertThat(report.total()).as("total").isEqualTo(amounts("0.67", "0.17", "0.50"));
        assertThat(report.days().get(DAY)).as("first day").isEqualTo(amounts("0.33", "0.00", "0.33"));
        assertThat(report.revenueEvents()).as("revenue events").isEqualTo(2);
        assertThat(report.refundEvents()).as("refund events").isEqualTo(1);
    }

    @Test
    void shouldSubtractTheRoundedRefundsFromTheRoundedGross() {
        // GIVEN: 1.015 EUR rounds to 1.02 and 0.005 EUR to 0.00, while their difference 1.010 rounds to 1.01
        final List<RevenueReport.Row> rows = List.of(row("EUR", false, "1.015", 1, null, null, null, null),
                row("EUR", true, "0.005", 1, null, null, null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "EUR", DAY, DAY);

        // THEN: net is what gross and refunds show, so the three always add up
        assertThat(report.total()).as("total").isEqualTo(amounts("1.02", "0.00", "1.02"));
    }

    @Test
    void shouldRoundToTheReportingCurrencysMinorUnit() {
        // GIVEN: 1 EUR = 161.5 JPY
        final List<RevenueReport.Row> rows = List.of(row("EUR", false, "1", 1, null, null, "161.5", DAY));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "JPY", DAY, DAY);

        // THEN
        assertThat(report.total().gross().toPlainString()).as("yen have no minor unit; half to even").isEqualTo("162");
        assertThat(report.currencies().getFirst().amounts().gross().toPlainString()).as("exact euros")
                .isEqualTo("1.00");
    }

    @Test
    void shouldKeepAmountsOutsideTheRangeOutOfTheDays() {
        // GIVEN
        final List<RevenueReport.Row> rows = List.of(row("EUR", false, "5", 1, null, null, null, null));

        // WHEN
        final RevenueReport.Report report = RevenueReport.of(rows, "EUR", DAY.plusDays(1), DAY.plusDays(1));

        // THEN
        assertThat(report.days()).as("days").containsOnlyKeys(DAY.plusDays(1));
        assertThat(report.total().gross()).as("still in the total").isEqualByComparingTo("5");
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"EUR, 2", "JPY, 0", "KWD, 3", "ARS, 2", "XYZ, 2", "XAU, 2"})
    void shouldKnowTheMinorUnitOfACurrency(final String currency, final int digits) {
        assertThat(RevenueReport.digits(currency)).as("digits of %s", currency).isEqualTo(digits);
    }

    private static RevenueReport.Row row(final String currency, final boolean refund, final String amount,
            final long events, final @Nullable String fromRate, final @Nullable LocalDate fromDate,
            final @Nullable String toRate, final @Nullable LocalDate toDate) {
        return row(DAY, currency, refund, amount, events, fromRate, fromDate, toRate, toDate);
    }

    private static RevenueReport.Row row(final LocalDate date, final String currency, final boolean refund,
            final String amount, final long events, final @Nullable String fromRate, final @Nullable LocalDate fromDate,
            final @Nullable String toRate, final @Nullable LocalDate toDate) {
        return new RevenueReport.Row(date, currency, refund, new BigDecimal(amount), events,
                fromRate == null ? null : new BigDecimal(fromRate), fromDate, toRate == null ? null
                : new BigDecimal(toRate), toDate);
    }

    private static RevenueReport.Amounts amounts(final String gross, final String refunds, final String net) {
        return new RevenueReport.Amounts(new BigDecimal(gross), new BigDecimal(refunds), new BigDecimal(net));
    }
}

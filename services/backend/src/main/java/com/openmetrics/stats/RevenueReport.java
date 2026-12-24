package com.openmetrics.stats;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * Converts the revenue of a range into the reporting currency (docs/ARCHITECTURE.md section 8.5, docs/metrics.md).
 *
 * <p>An amount in currency C on local date d becomes {@code amount × rate(R) ÷ rate(C)}, where a rate is units per
 * euro (1 for EUR) and R is the reporting currency: the latest ECB rate on or before d, at most {@value #MAX_RATE_AGE}
 * days older than d. An amount already in R is not converted. An amount whose rate (or R's) is missing or older is
 * left out of the converted amounts and counted in its currency's {@code unconvertedEvents}.
 *
 * <p>Gross and refunds are rounded to R's minor unit (half to even), and net is their difference, so the three always
 * add up; each day is rounded on its own. Totals in an original currency are exact.
 */
final class RevenueReport {

    /** How many days before an event its rate may be; holidays and weekends are shorter. */
    static final int MAX_RATE_AGE = 7;

    private static final String EUR = "EUR";

    /**
     * The revenue of one local date, original currency and kind, as {@link StatsQueries#revenue} returns it.
     *
     * @param date the local date
     * @param currency the original currency
     * @param refund whether the events are refunds
     * @param amount their summed amounts
     * @param events how many events
     * @param fromRate the currency's rate per euro, or {@code null}
     * @param fromDate the date of that rate, or {@code null}
     * @param toRate the reporting currency's rate per euro, or {@code null}
     * @param toDate the date of that rate, or {@code null}
     */
    record Row(LocalDate date, String currency, boolean refund, BigDecimal amount, long events,
            @Nullable BigDecimal fromRate, @Nullable LocalDate fromDate, @Nullable BigDecimal toRate,
            @Nullable LocalDate toDate) {

        Row {
            Objects.requireNonNull(date, "date must not be null");
            Objects.requireNonNull(currency, "currency must not be null");
            Objects.requireNonNull(amount, "amount must not be null");
        }
    }

    /**
     * Gross, refunds and net in one currency.
     *
     * @param gross revenue of the events other than refunds
     * @param refunds revenue of the refunds
     * @param net gross − refunds
     */
    record Amounts(BigDecimal gross, BigDecimal refunds, BigDecimal net) {
    }

    /**
     * The totals of one original currency.
     *
     * @param currency the ISO 4217 code
     * @param amounts exact amounts
     * @param revenueEvents events other than refunds
     * @param refundEvents refunds
     * @param unconvertedEvents events left out of the converted amounts
     */
    record CurrencyTotal(String currency, Amounts amounts, long revenueEvents, long refundEvents,
            long unconvertedEvents) {
    }

    /**
     * The first and last date of the rates used.
     *
     * @param first the earliest
     * @param last the latest
     */
    record RatesUsed(LocalDate first, LocalDate last) {
    }

    /**
     * A converted report.
     *
     * @param total converted amounts of the range
     * @param revenueEvents events other than refunds, in any currency
     * @param refundEvents refunds, in any currency
     * @param rates the rates used, or {@code null} if no amount needed one
     * @param currencies totals per original currency, by code
     * @param days converted amounts of each local date of the range, oldest first
     */
    record Report(Amounts total, long revenueEvents, long refundEvents, @Nullable RatesUsed rates,
            List<CurrencyTotal> currencies, Map<LocalDate, Amounts> days) {
    }

    private static final class Sums {

        private BigDecimal gross = BigDecimal.ZERO;

        private BigDecimal refunds = BigDecimal.ZERO;

        private long revenueEvents;

        private long refundEvents;

        private long unconvertedEvents;

        void add(final boolean refund, final BigDecimal amount) {
            if (refund) {
                refunds = refunds.add(amount);
            } else {
                gross = gross.add(amount);
            }
        }

        Amounts rounded(final int digits) {
            final BigDecimal roundedGross = gross.setScale(digits, RoundingMode.HALF_EVEN);
            final BigDecimal roundedRefunds = refunds.setScale(digits, RoundingMode.HALF_EVEN);
            return new Amounts(roundedGross, roundedRefunds, roundedGross.subtract(roundedRefunds));
        }
    }

    private RevenueReport() {
    }

    /**
     * Converts the rows of a range.
     *
     * @param rows the rows of {@link StatsQueries#revenue}
     * @param reportingCurrency the ISO 4217 code to convert to
     * @param from the first local date of the range
     * @param to the last local date of the range
     * @return the report
     */
    static Report of(final List<Row> rows, final String reportingCurrency, final LocalDate from, final LocalDate to) {
        Objects.requireNonNull(reportingCurrency, "reportingCurrency must not be null");
        final Sums total = new Sums();
        final Map<String, Sums> currencies = new TreeMap<>();
        final Map<LocalDate, Sums> days = new TreeMap<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            days.put(date, new Sums());
        }
        @Nullable LocalDate first = null;
        @Nullable LocalDate last = null;
        for (final Row row : rows) {
            final Sums currency = currencies.computeIfAbsent(row.currency(), key -> new Sums());
            currency.add(row.refund(), row.amount());
            if (row.refund()) {
                currency.refundEvents += row.events();
                total.refundEvents += row.events();
            } else {
                currency.revenueEvents += row.events();
                total.revenueEvents += row.events();
            }
            final BigDecimal converted;
            if (row.currency().equals(reportingCurrency)) {
                converted = row.amount();
            } else {
                final @Nullable BigDecimal fromRate = rate(row.currency(), row.fromRate(), row.fromDate(), row.date());
                final @Nullable BigDecimal toRate = rate(reportingCurrency, row.toRate(), row.toDate(), row.date());
                if (fromRate == null || toRate == null) {
                    currency.unconvertedEvents += row.events();
                    continue;
                }
                converted = row.amount().multiply(toRate).divide(fromRate, MathContext.DECIMAL128);
                // The euro has no rates of its own (FxRates), so its date is null
                for (final @Nullable LocalDate used : new LocalDate[] {row.fromDate(), row.toDate()}) {
                    if (used != null) {
                        first = first == null || used.isBefore(first) ? used : first;
                        last = last == null || used.isAfter(last) ? used : last;
                    }
                }
            }
            total.add(row.refund(), converted);
            final @Nullable Sums day = days.get(row.date());
            if (day != null) {
                day.add(row.refund(), converted);
            }
        }
        final int digits = digits(reportingCurrency);
        final List<CurrencyTotal> totals = new ArrayList<>();
        currencies.forEach((code, sums) -> totals.add(new CurrencyTotal(code, exact(sums, digits(code)),
                sums.revenueEvents, sums.refundEvents, sums.unconvertedEvents)));
        final Map<LocalDate, Amounts> rounded = new TreeMap<>();
        days.forEach((date, sums) -> rounded.put(date, sums.rounded(digits)));
        return new Report(total.rounded(digits), total.revenueEvents, total.refundEvents,
                first == null ? null : new RatesUsed(first, Objects.requireNonNull(last)), List.copyOf(totals),
                rounded);
    }

    /** A currency's rate per euro for a date: 1 for EUR, {@code null} if missing or too old. */
    private static @Nullable BigDecimal rate(final String currency, final @Nullable BigDecimal rate,
            final @Nullable LocalDate rateDate, final LocalDate date) {
        if (EUR.equals(currency)) {
            return BigDecimal.ONE;
        }
        if (rate == null || rateDate == null || rate.signum() <= 0 || rateDate.isBefore(date.minusDays(MAX_RATE_AGE))) {
            return null;
        }
        return rate;
    }

    /** Exact amounts, with at least the currency's minor unit. */
    private static Amounts exact(final Sums sums, final int digits) {
        return new Amounts(exact(sums.gross, digits), exact(sums.refunds, digits),
                exact(sums.gross.subtract(sums.refunds), digits));
    }

    private static BigDecimal exact(final BigDecimal amount, final int digits) {
        final BigDecimal stripped = amount.stripTrailingZeros();
        return stripped.scale() < digits ? stripped.setScale(digits) : stripped;
    }

    /** The decimal places of a currency's minor unit; 2 if Java does not know the code. */
    static int digits(final String currency) {
        try {
            final int digits = Currency.getInstance(currency).getDefaultFractionDigits();
            return digits < 0 ? 2 : digits;
        } catch (final IllegalArgumentException exception) {
            return 2;
        }
    }
}

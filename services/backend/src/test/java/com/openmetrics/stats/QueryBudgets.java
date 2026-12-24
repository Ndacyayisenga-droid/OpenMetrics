package com.openmetrics.stats;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The performance budgets of the main stats queries (tools/benchmark/budgets.json) and the measured p95 durations
 * they are checked against, for {@link QueryBudgetsBenchmark}.
 */
final class QueryBudgets {

    private QueryBudgets() {
    }

    /**
     * The budgets file.
     *
     * @param scale the factor of the generated data the budgets are for (ordering-key.mjs: 1 is 100 million events
     *     a month for the large site)
     * @param runs the measured runs of each query, after one warm-up run
     * @param p95Ms the most the p95 duration may be, in milliseconds, by site size and query
     */
    record Budgets(double scale, int runs, Map<String, Map<String, Double>> p95Ms) {

        Budgets {
            p95Ms = Map.copyOf(Objects.requireNonNull(p95Ms, "p95Ms must not be null"));
        }

        /** The budget of one query for one site size; {@code null} if it has none. */
        @Nullable Double budget(final String size, final String query) {
            final Map<String, Double> queries = p95Ms.get(size);
            return queries == null ? null : queries.get(query);
        }
    }

    /**
     * One query's measurement for one site size.
     *
     * @param size the site size (large, medium, small)
     * @param query the query's name
     * @param p50Ms the median duration
     * @param p95Ms the 95th percentile of the durations
     * @param budgetMs the budget, or {@code null} if the query has none
     */
    record Result(String size, String query, double p50Ms, double p95Ms, @Nullable Double budgetMs) {

        /** Whether the query has no budget or its p95 is over it. */
        boolean failed() {
            return budgetMs == null || p95Ms > budgetMs;
        }
    }

    /**
     * The nearest-rank percentile of some durations.
     *
     * @param durations the durations, in milliseconds; not empty
     * @param percent the percentile, 1 to 100
     * @return the smallest duration that at least {@code percent} percent of the durations do not exceed
     */
    static double percentile(final List<Double> durations, final int percent) {
        if (durations.isEmpty()) {
            throw new IllegalArgumentException("durations must not be empty");
        }
        if (percent < 1 || percent > 100) {
            throw new IllegalArgumentException("percent must be between 1 and 100");
        }
        final List<Double> sorted = durations.stream().sorted().toList();
        final int rank = (int) Math.ceil(percent / 100.0 * sorted.size());
        return sorted.get(rank - 1);
    }

    /** The measurement of one query from its durations, with its budget. */
    static Result result(final String size, final String query, final List<Double> durations,
            final Budgets budgets) {
        return new Result(size, query, round(percentile(durations, 50)), round(percentile(durations, 95)),
                budgets.budget(size, query));
    }

    /** The failures among the results, one line each: queries over their budget and queries without one. */
    static List<String> failures(final List<Result> results) {
        final List<String> failures = new ArrayList<>();
        for (final Result result : results) {
            if (result.budgetMs() == null) {
                failures.add("%s site, %s: no budget in tools/benchmark/budgets.json (p95 %s ms)"
                        .formatted(result.size(), result.query(), format(result.p95Ms())));
            } else if (result.failed()) {
                failures.add("%s site, %s: p95 %s ms is over the budget of %s ms".formatted(result.size(),
                        result.query(), format(result.p95Ms()), format(result.budgetMs())));
            }
        }
        return failures;
    }

    /** The results as a Markdown report. */
    static String markdown(final List<Result> results, final String heading, final boolean enforced) {
        final StringBuilder report = new StringBuilder("# ").append(heading).append("\n\n");
        if (!enforced) {
            report.append("The data's scale or the number of runs differs from tools/benchmark/budgets.json, so the ")
                    .append("budgets were not enforced.\n\n");
        }
        report.append("| Site | Query | p50 (ms) | p95 (ms) | Budget (ms) | |\n| --- | --- | --- | --- | --- | --- |\n");
        for (final Result result : results) {
            final Double budget = result.budgetMs();
            report.append("| %s | %s | %s | %s | %s | %s |\n".formatted(result.size(), result.query(),
                    format(result.p50Ms()), format(result.p95Ms()), budget == null ? "–" : format(budget),
                    result.failed() ? "✖" : "✔"));
        }
        return report.toString();
    }

    private static double round(final double milliseconds) {
        return Math.round(milliseconds * 10) / 10.0;
    }

    private static String format(final double milliseconds) {
        return String.format(Locale.ROOT, "%.1f", milliseconds);
    }
}

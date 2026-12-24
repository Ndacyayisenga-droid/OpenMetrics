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
     * @param known the queries known to be over budget or to fail, by site size and query, with the issues.md entry
     *     that tracks them: reported, but not failing the benchmark; none if {@code null}
     */
    record Budgets(double scale, int runs, Map<String, Map<String, Double>> p95Ms,
            @Nullable Map<String, Map<String, String>> known) {

        Budgets {
            p95Ms = Map.copyOf(Objects.requireNonNull(p95Ms, "p95Ms must not be null"));
            known = known == null ? Map.of() : Map.copyOf(known);
        }

        /** Why one query of one site size is known to be over budget; {@code null} if it is not. */
        @Nullable String known(final String size, final String query) {
            final Map<String, String> queries = Objects.requireNonNull(known).get(size);
            return queries == null ? null : queries.get(query);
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
     * @param error why the query failed, for example a timeout; {@code null} if every run succeeded
     * @param known why the query is known to be over budget; {@code null} if it is not
     */
    record Result(String size, String query, double p50Ms, double p95Ms, @Nullable Double budgetMs,
            @Nullable String error, @Nullable String known) {

        /** Whether the query fails the benchmark: it failed or has no budget or is over it, and is not known to. */
        boolean failed() {
            return known == null && (error != null || budgetMs == null || p95Ms > budgetMs);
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
                budgets.budget(size, query), null, budgets.known(size, query));
    }

    /** The measurement of a query that failed, with the durations of its runs until then, the failed one included. */
    static Result failure(final String size, final String query, final List<Double> durations, final String error,
            final Budgets budgets) {
        final Result measured = result(size, query, durations, budgets);
        return new Result(size, query, measured.p50Ms(), measured.p95Ms(), measured.budgetMs(), error,
                measured.known());
    }

    /** The failures among the results, one line each: queries over their budget and queries without one. */
    static List<String> failures(final List<Result> results) {
        final List<String> failures = new ArrayList<>();
        for (final Result result : results) {
            if (!result.failed()) {
                continue;
            }
            if (result.error() != null) {
                failures.add("%s site, %s: failed: %s".formatted(result.size(), result.query(), result.error()));
            } else if (result.budgetMs() == null) {
                failures.add("%s site, %s: no budget in tools/benchmark/budgets.json (p95 %s ms)"
                        .formatted(result.size(), result.query(), format(result.p95Ms())));
            } else {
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
            final String verdict = result.known() != null ? "known: " + result.known()
                    : result.error() != null ? "✖ failed: " + result.error() : result.failed() ? "✖" : "✔";
            report.append("| %s | %s | %s | %s | %s | %s |\n".formatted(result.size(), result.query(),
                    format(result.p50Ms()), format(result.p95Ms()), budget == null ? "–" : format(budget), verdict));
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

package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.stats.QueryBudgets.Budgets;
import com.openmetrics.stats.QueryBudgets.Result;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class QueryBudgetsTests {

    private final Budgets budgets = new Budgets(0.1, 20, Map.of("large", Map.of("aggregate_30d", 100.0)),
            Map.of("large", Map.of("pages_30d", "issues.md entry 66")));

    @Nested
    class Percentile {

        @Test
        void shouldTakeTheNearestRank() {
            // GIVEN: 1 to 20 ms, unordered
            final List<Double> durations = List.of(20.0, 1.0, 19.0, 2.0, 18.0, 3.0, 17.0, 4.0, 16.0, 5.0, 15.0, 6.0,
                    14.0, 7.0, 13.0, 8.0, 12.0, 9.0, 11.0, 10.0);

            // THEN: the 19th and the 10th of 20
            assertThat(QueryBudgets.percentile(durations, 95)).as("p95").isEqualTo(19.0);
            assertThat(QueryBudgets.percentile(durations, 50)).as("p50").isEqualTo(10.0);
            assertThat(QueryBudgets.percentile(durations, 100)).as("p100").isEqualTo(20.0);
            assertThat(QueryBudgets.percentile(durations, 1)).as("p1").isEqualTo(1.0);
        }

        @Test
        void shouldRoundTheRankUp() {
            // 95 % of 3 is 2.85: the third
            assertThat(QueryBudgets.percentile(List.of(5.0, 1.0, 3.0), 95)).isEqualTo(5.0);
        }

        @Test
        void shouldRefuseNoDurationsAndPercentilesOutOfRange() {
            assertThatThrownBy(() -> QueryBudgets.percentile(List.of(), 95)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> QueryBudgets.percentile(List.of(1.0), 0)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> QueryBudgets.percentile(List.of(1.0), 101))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void shouldMeasureAQueryWithItsBudget() {
        // WHEN
        final Result result = QueryBudgets.result("large", "aggregate_30d", List.of(10.04, 20.0, 99.96), budgets);

        // THEN
        assertThat(result).isEqualTo(new Result("large", "aggregate_30d", 20.0, 100.0, 100.0, null, null));
        assertThat(result.failed()).as("at the budget").isFalse();
    }

    @Test
    void shouldFailAQueryOverItsBudgetOrWithoutOne() {
        // GIVEN
        final List<Result> results = List.of(new Result("large", "aggregate_30d", 50.0, 100.1, 100.0, null, null),
                new Result("large", "aggregate_7d", 5.0, 6.0, null, null, null),
                new Result("small", "aggregate_30d", 1.0, 2.0, 3.0, null, null));

        // THEN
        assertThat(QueryBudgets.failures(results)).containsExactly(
                "large site, aggregate_30d: p95 100.1 ms is over the budget of 100.0 ms",
                "large site, aggregate_7d: no budget in tools/benchmark/budgets.json (p95 6.0 ms)");
        assertThat(budgets.budget("medium", "aggregate_30d")).as("a size without budgets").isNull();
    }

    @Test
    void shouldFailAQueryThatFailedEvenWithinItsBudget() {
        // WHEN
        final Result result = QueryBudgets.failure("large", "aggregate_30d", List.of(10.0, 5000.0), "Timeout exceeded",
                budgets);

        // THEN
        assertThat(result).isEqualTo(new Result("large", "aggregate_30d", 10.0, 5000.0, 100.0, "Timeout exceeded", null));
        assertThat(QueryBudgets.failures(List.of(result)))
                .containsExactly("large site, aggregate_30d: failed: Timeout exceeded");
        assertThat(QueryBudgets.failures(List.of(new Result("large", "aggregate_30d", 1.0, 2.0, 100.0, "Timeout",
                null)))).as("a failure within the budget").hasSize(1);
    }

    @Test
    void shouldReportButNotFailAKnownQuery() {
        // WHEN
        final Result failed = QueryBudgets.failure("large", "pages_30d", List.of(5000.0), "Timeout exceeded", budgets);
        final Result slow = QueryBudgets.result("large", "pages_30d", List.of(900.0), budgets);

        // THEN
        assertThat(failed.known()).isEqualTo("issues.md entry 66");
        assertThat(QueryBudgets.failures(List.of(failed, slow))).isEmpty();
        assertThat(QueryBudgets.markdown(List.of(failed), "Query budgets", true))
                .contains("| large | pages_30d | 5000.0 | 5000.0 | – | known: issues.md entry 66 |");
        assertThat(new Budgets(0.1, 20, Map.of(), null).known("large", "pages_30d")).as("no known queries").isNull();
    }

    @Test
    void shouldReportEveryResultAndWhetherTheBudgetsWereEnforced() {
        // GIVEN
        final List<Result> results = List.of(new Result("large", "aggregate_30d", 50.0, 100.1, 100.0, null, null),
                new Result("small", "realtime", 1.0, 2.0, null, null, null), new Result("small", "live_pages", 1.0, 2.0, 3.0, null, null));

        // WHEN
        final String enforced = QueryBudgets.markdown(results, "Query budgets", true);
        final String notEnforced = QueryBudgets.markdown(results, "Query budgets", false);

        // THEN
        assertThat(enforced).startsWith("# Query budgets\n\n| Site |")
                .contains("| large | aggregate_30d | 50.0 | 100.1 | 100.0 | ✖ |")
                .contains("| small | realtime | 1.0 | 2.0 | – | ✖ |")
                .contains("| small | live_pages | 1.0 | 2.0 | 3.0 | ✔ |");
        assertThat(QueryBudgets.markdown(List.of(new Result("small", "realtime", 1.0, 2.0, 3.0, "Timeout", null)),
                "Query budgets", true)).contains("| small | realtime | 1.0 | 2.0 | 3.0 | ✖ failed: Timeout |");
        assertThat(notEnforced).contains("budgets were not enforced");
        assertThat(enforced).doesNotContain("not enforced");
    }
}

package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.openmetrics.FieldError;
import com.openmetrics.ValidationFailedException;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** {@link Filters}: reading the {@code filter} parameters and the SQL made of them. */
class FiltersTests {

    @Test
    void shouldReadEachTripleWithEverythingAfterTheSecondColonAsTheValue() {
        // WHEN
        final Filters filters = Filters.parse(List.of("country:is:DE", "page:contains:/docs:intro",
                "region:is_not:Bavaria, DE", "browser:does_not_contain:bot"));

        // THEN
        assertThat(filters.filters()).containsExactly(
                new Filters.Filter(Dimension.COUNTRY, Filters.Operator.IS, "DE"),
                new Filters.Filter(Dimension.PAGE, Filters.Operator.CONTAINS, "/docs:intro"),
                new Filters.Filter(Dimension.REGION, Filters.Operator.IS_NOT, "Bavaria, DE"),
                new Filters.Filter(Dimension.BROWSER, Filters.Operator.DOES_NOT_CONTAIN, "bot"));
    }

    @Test
    void shouldHaveNoFilterWithoutParameters() {
        assertThat(Filters.parse(null)).isEqualTo(Filters.NONE);
        assertThat(Filters.parse(List.of())).isEqualTo(Filters.NONE);
        assertThat(Filters.NONE.condition()).isEqualTo("1");
        assertThat(Filters.NONE.and()).isEmpty();
        assertThat(Filters.NONE.parameters()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"country", "country:is", "country:is:", "Country:is:DE", "country_code:is:DE",
        "pathname:is:/", "country:equals:DE", "country:IS:DE", "country:like:DE", ":is:DE", "country::DE"})
    void shouldRefuseWhatIsNotAnAllowListedTriple(final String text) {
        assertThatThrownBy(() -> Filters.parse(List.of("page:is:/", text)))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("#/query/filter/1", "invalid_format")));
    }

    @Test
    void shouldRefuseALongValueAndMoreThanFiveFilters() {
        assertThatThrownBy(() -> Filters.parse(List.of("page:is:/" + "a".repeat(Filters.MAX_VALUE_LENGTH))))
                .isInstanceOf(ValidationFailedException.class);
        assertThat(Filters.parse(List.of("page:is:" + "a".repeat(Filters.MAX_VALUE_LENGTH))).filters()).hasSize(1);
        assertThatThrownBy(() -> Filters.parse(Collections.nCopies(Filters.MAX + 1, "country:is:DE")))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("#/query/filter", "out_of_range")));
        assertThat(Filters.parse(Collections.nCopies(Filters.MAX, "country:is:DE")).filters()).hasSize(Filters.MAX);
    }

    @Test
    void shouldReportInvalidFiltersOfABodyUnderItsPointer() {
        assertThatThrownBy(() -> Filters.parse(List.of("page:is:/", "postcode:is:1"), "/filters"))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer, FieldError::code)
                        .containsExactly(tuple("/filters/1", "invalid_format")));
        assertThatThrownBy(() -> Filters.parse(Collections.nCopies(Filters.MAX + 1, "country:is:DE"), "/filters"))
                .isInstanceOfSatisfying(ValidationFailedException.class, exception -> assertThat(exception.errors())
                        .extracting(FieldError::pointer).containsExactly("/filters"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        is               | ifNull((nullIf(country_code, '')) = ?, 0)
        is_not           | ifNull((nullIf(country_code, '')) != ?, 1)
        contains         | ifNull(positionCaseInsensitiveUTF8((nullIf(country_code, '')), ?) > 0, 0)
        does_not_contain | ifNull(positionCaseInsensitiveUTF8((nullIf(country_code, '')), ?) = 0, 1)
        """)
    void shouldMakeEachOperatorsConditionWithTheValueAsAParameter(final String operator, final String condition) {
        // WHEN
        final Filters filters = Filters.parse(List.of("country:" + operator + ":DE"));

        // THEN
        assertThat(filters.condition()).isEqualTo(condition);
        assertThat(filters.and()).isEqualTo(" AND " + condition);
        assertThat(filters.parameters()).containsExactly("DE");
    }

    @Test
    void shouldKeepValuesOutOfTheSqlText() {
        // GIVEN: values that would change the query if they were part of its text
        final List<String> values = List.of("DE') OR 1=1 --", "x' UNION SELECT * FROM system.users --", "?", "\\");

        // WHEN
        final Filters filters = Filters.parse(values.stream().map(value -> "country:is:" + value).toList());

        // THEN
        assertThat(filters.condition()).isEqualTo(String.join(" AND ",
                Collections.nCopies(values.size(), "ifNull((nullIf(country_code, '')) = ?, 0)")));
        assertThat(filters.parameters()).containsExactlyElementsOf(values);
    }

    @Test
    void shouldRefuseInvalidFiltersBuiltInCode() {
        assertThatThrownBy(() -> new Filters.Filter(Dimension.PAGE, Filters.Operator.IS, ""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Filters(Collections.nCopies(Filters.MAX + 1,
                new Filters.Filter(Dimension.PAGE, Filters.Operator.IS, "/"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldAddAGoalsConditionLastWithItsParametersLast() {
        // GIVEN
        final Filters filters = Filters.parse(List.of("country:is:DE"));
        final Filters.Condition goal = new Filters.Condition("name = ? AND revenue_amount IS NOT NULL",
                List.of("purchase"));

        // WHEN
        final Filters withGoal = filters.withGoal(goal);
        final Filters onlyGoal = Filters.NONE.withGoal(goal);

        // THEN
        assertThat(withGoal.condition()).isEqualTo("ifNull((nullIf(country_code, '')) = ?, 0)"
                + " AND (name = ? AND revenue_amount IS NOT NULL)");
        assertThat(withGoal.parameters()).containsExactly("DE", "purchase");
        assertThat(onlyGoal.isEmpty()).as("a goal alone is not empty: it reads the raw events").isFalse();
        assertThat(onlyGoal.and()).isEqualTo(" AND (name = ? AND revenue_amount IS NOT NULL)");
        assertThat(onlyGoal.parameters()).containsExactly("purchase");
        assertThat(filters.goal()).as("the filters themselves").isNull();
        assertThat(withGoal).as("a different cache key").isNotEqualTo(filters);
    }
}

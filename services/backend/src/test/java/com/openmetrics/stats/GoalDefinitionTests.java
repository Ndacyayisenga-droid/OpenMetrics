package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.stats.GoalRepository.CountBy;
import com.openmetrics.stats.GoalRepository.Definition;
import com.openmetrics.stats.GoalRepository.Type;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The event condition of each type of goal ({@link Definition#condition()}). */
class GoalDefinitionTests {

    @ParameterizedTest(name = "{0} is LIKE {1}")
    @CsvSource(delimiter = '|', textBlock = """
            /pricing       | /pricing
            /blog/*        | /blog/%
            /*/docs*       | /%/docs%
            /50%_off       | /50\\%\\_off
            /a\\b         | /a\\\\b
            """)
    void shouldMatchAPageviewsPathWithAStarForAnyCharacters(final String path, final String like) {
        // WHEN
        final Filters.Condition condition = new Definition("Page", Type.PAGEVIEW, path, null, CountBy.VISITS)
                .condition();

        // THEN
        assertThat(condition.sql()).isEqualTo("name = 'pageview' AND pathname LIKE ?");
        assertThat(condition.parameters()).containsExactly(like);
    }

    @Test
    void shouldMatchAnEventByNameAndARevenueEventOnlyWithRevenue() {
        assertThat(new Definition("Signup", Type.EVENT, null, "signup", CountBy.VISITORS).condition())
                .isEqualTo(new Filters.Condition("name = ?", List.of("signup")));
        assertThat(new Definition("Purchase", Type.REVENUE, null, "purchase", CountBy.VISITS).condition())
                .isEqualTo(new Filters.Condition("name = ? AND revenue_amount IS NOT NULL", List.of("purchase")));
    }

    @Test
    void shouldRefuseADefinitionWhoseTypeDoesNotFitItsTarget() {
        assertThatThrownBy(() -> new Definition("Page", Type.PAGEVIEW, null, null, CountBy.VISITS))
                .as("pageview without a path").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Definition("Page", Type.PAGEVIEW, "/a", "signup", CountBy.VISITS))
                .as("pageview with an event name").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Definition("Signup", Type.EVENT, "/a", "signup", CountBy.VISITS))
                .as("event with a path").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Definition("Signup", Type.REVENUE, null, null, CountBy.VISITS))
                .as("revenue without an event name").isInstanceOf(IllegalArgumentException.class);
    }
}

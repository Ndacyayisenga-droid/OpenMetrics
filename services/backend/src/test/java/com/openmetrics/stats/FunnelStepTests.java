package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openmetrics.stats.FunnelRepository.Definition;
import com.openmetrics.stats.FunnelRepository.Step;
import com.openmetrics.stats.FunnelRepository.StepType;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The steps of a funnel ({@link Step}) and their event conditions. */
class FunnelStepTests {

    @Test
    void shouldMatchAPageviewStepLikeAPageviewGoal() {
        // WHEN
        final Filters.Condition condition = new Step(StepType.PAGEVIEW, "/blog/*", null).condition();

        // THEN
        assertThat(condition).as("condition of a pageview step")
                .isEqualTo(new Filters.Condition("name = 'pageview' AND pathname LIKE ?", List.of("/blog/%")));
    }

    @Test
    void shouldMatchAnEventStepByName() {
        // WHEN
        final Filters.Condition condition = new Step(StepType.EVENT, null, "signup").condition();

        // THEN
        assertThat(condition).as("condition of an event step")
                .isEqualTo(new Filters.Condition("name = ?", List.of("signup")));
    }

    @Test
    void shouldRefuseAStepWithTheWrongTarget() {
        assertThatThrownBy(() -> new Step(StepType.PAGEVIEW, null, "signup")).as("pageview step with an event name")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Step(StepType.PAGEVIEW, "/", "signup")).as("pageview step with both")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Step(StepType.EVENT, "/", null)).as("event step with a path")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Step(StepType.EVENT, null, null)).as("event step without a name")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldCopyTheStepsOfADefinition() {
        // GIVEN
        final List<Step> steps = new ArrayList<>(List.of(new Step(StepType.PAGEVIEW, "/", null),
                new Step(StepType.EVENT, null, "signup")));

        // WHEN
        final Definition definition = new Definition("Signup", steps);
        steps.clear();

        // THEN
        assertThat(definition.steps()).as("steps after the caller's list changed").hasSize(2);
    }
}

package com.openmetrics.plans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** {@link Allowance} and {@link Plan#allowance}. */
class AllowanceTests {

    @Test
    void shouldLimitToThePlansQuantityButNeverAboveTheTechnicalLimit() {
        // THEN
        assertThat(Allowance.of(3).limit(50)).as("the plan's quantity").isEqualTo(3);
        assertThat(Allowance.of(80).limit(50)).as("the technical limit").isEqualTo(50);
        assertThat(Allowance.UNLIMITED.limit(50)).as("no limit in the plan").isEqualTo(50);
        assertThat(Allowance.NONE.limit(50)).as("not included").isZero();
        assertThat(Allowance.of(0).limit(50)).as("included with none").isZero();
    }

    @Test
    void shouldRefuseAQuantityThatCannotBe() {
        // THEN
        assertThatThrownBy(() -> Allowance.of(-1)).as("negative").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Allowance(false, 5L)).as("a quantity of a feature not included")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldNotIncludeAFeatureThePlanDoesNotList() {
        // GIVEN
        final Plan plan = new Plan("team", "Team", Map.of(Feature.API_KEYS, Allowance.of(5)));

        // THEN
        assertThat(plan.allowance(Feature.API_KEYS)).as("listed").isEqualTo(Allowance.of(5));
        assertThat(plan.allowance(Feature.SHARED_LINKS)).as("not listed").isEqualTo(Allowance.NONE);
    }
}

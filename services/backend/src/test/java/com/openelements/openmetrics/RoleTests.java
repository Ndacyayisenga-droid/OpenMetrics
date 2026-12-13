package com.openelements.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class RoleTests {

    @ParameterizedTest
    @EnumSource(Role.class)
    void shouldIncludeEveryRoleInRoleAll(final Role role) {
        // THEN
        assertThat(Role.ALL.includes(role)).as("ALL includes %s", role).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "APP, APP, true", "APP, INGEST, false", "APP, WORKER, false", "APP, ALL, false",
        "INGEST, INGEST, true", "INGEST, APP, false",
        "WORKER, WORKER, true", "WORKER, APP, false"
    })
    void shouldIncludeOnlyItselfInOtherRoles(final Role current, final Role other, final boolean expected) {
        // THEN
        assertThat(current.includes(other)).as("%s includes %s", current, other).isEqualTo(expected);
    }
}

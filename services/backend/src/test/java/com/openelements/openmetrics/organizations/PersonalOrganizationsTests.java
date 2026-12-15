package com.openelements.openmetrics.organizations;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The name of a user's personal organization; migration V9 names organizations of existing users the same way. */
class PersonalOrganizationsTests {

    @Test
    void shouldUseTheDisplayName() {
        // WHEN / THEN
        assertThat(PersonalOrganizations.nameFor(" Ada Lovelace ", "ada@example.com")).as("name")
                .isEqualTo("Ada Lovelace");
    }

    @Test
    void shouldFallBackToTheLocalPartOfTheEmailAddress() {
        // WHEN / THEN
        assertThat(PersonalOrganizations.nameFor(null, "ada@example.com")).as("name without display name")
                .isEqualTo("ada");
        assertThat(PersonalOrganizations.nameFor("  ", "ada@example.com")).as("name with a blank display name")
                .isEqualTo("ada");
    }

    @Test
    void shouldFallBackToPersonalWithoutAUsableName() {
        // WHEN / THEN
        assertThat(PersonalOrganizations.nameFor(null, "@example.com")).as("name").isEqualTo("Personal");
    }

    @Test
    void shouldCutTheNameToTheColumnLength() {
        // WHEN
        final String name = PersonalOrganizations.nameFor("x".repeat(250), "ada@example.com");

        // THEN
        assertThat(name).as("name").hasSize(100);
    }
}

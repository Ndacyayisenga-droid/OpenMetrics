package com.openelements.openmetrics.organizations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** The authorization decisions of each role (contracts/openapi.yaml, "Authorization"). */
class OrganizationRoleTests {

    @ParameterizedTest(name = "{0}: read site {1}, manage site {2}, manage organization {3}")
    @CsvSource({
        "OWNER,  true, true,  true",
        "ADMIN,  true, true,  false",
        "VIEWER, true, false, false"
    })
    void shouldGrantEachRoleItsDecisions(final OrganizationRole role, final boolean readSite, final boolean manageSite,
            final boolean manageOrganization) {
        // WHEN / THEN
        assertThat(role.canReadSite()).as("%s can read sites", role).isEqualTo(readSite);
        assertThat(role.canManageSite()).as("%s can manage sites", role).isEqualTo(manageSite);
        assertThat(role.canManageOrganization()).as("%s can manage the organization", role).isEqualTo(manageOrganization);
    }

    @Nested
    class StoredValues {

        @ParameterizedTest
        @EnumSource(OrganizationRole.class)
        void shouldReadTheValueItStores(final OrganizationRole role) {
            // WHEN
            final OrganizationRole read = OrganizationRole.of(role.value());

            // THEN
            assertThat(read).as("role read from %s", role.value()).isEqualTo(role);
        }

        @Test
        void shouldUseTheValuesOfTheContract() {
            // WHEN / THEN
            assertThat(OrganizationRole.values()).extracting(OrganizationRole::value).as("stored values")
                    .containsExactly("owner", "admin", "viewer");
        }

        @Test
        void shouldRefuseAnUnknownValue() {
            // WHEN / THEN
            assertThatThrownBy(() -> OrganizationRole.of("editor")).as("unknown role")
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("editor");
        }
    }
}

package com.openmetrics.organizations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** The authorization decisions of each role (contracts/openapi.yaml, "Authorization"). */
class OrganizationRoleTests {

    @ParameterizedTest(name = "{0}: read site {1}, edit analysis {2}, manage site {3}, audit log {4}, manage organization {5}")
    @CsvSource({
        "OWNER,  true, true,  true,  true,  true",
        "ADMIN,  true, true,  true,  true,  false",
        "EDITOR, true, true,  false, false, false",
        "VIEWER, true, false, false, false, false"
    })
    void shouldGrantEachRoleItsDecisions(final OrganizationRole role, final boolean readSite,
            final boolean editAnalysis, final boolean manageSite, final boolean readAuditLog,
            final boolean manageOrganization) {
        // WHEN / THEN
        assertThat(role.canReadSite()).as("%s can read sites", role).isEqualTo(readSite);
        assertThat(role.canEditAnalysis()).as("%s can edit the analysis", role).isEqualTo(editAnalysis);
        assertThat(role.canManageSite()).as("%s can manage sites", role).isEqualTo(manageSite);
        assertThat(role.canReadAuditLog()).as("%s can read the audit log", role).isEqualTo(readAuditLog);
        assertThat(role.canManageOrganization()).as("%s can manage the organization", role).isEqualTo(manageOrganization);
    }

    @ParameterizedTest(name = "{0} manages members: {1}")
    @CsvSource({"OWNER, true", "ADMIN, true", "EDITOR, false", "VIEWER, false"})
    void shouldLetOwnersAndAdminsManageMembers(final OrganizationRole role, final boolean manageMembers) {
        // WHEN / THEN
        assertThat(role.canManageMembers()).as("%s can manage members", role).isEqualTo(manageMembers);
    }

    @ParameterizedTest(name = "{0} includes {1}: {2}")
    @CsvSource({
        "OWNER,  OWNER,  true", "OWNER,  ADMIN,  true", "OWNER,  EDITOR, true", "OWNER,  VIEWER, true",
        "ADMIN,  OWNER,  false", "ADMIN,  ADMIN,  true", "ADMIN,  EDITOR, true", "ADMIN,  VIEWER, true",
        "EDITOR, OWNER,  false", "EDITOR, ADMIN,  false", "EDITOR, EDITOR, true", "EDITOR, VIEWER, true",
        "VIEWER, OWNER,  false", "VIEWER, ADMIN,  false", "VIEWER, EDITOR, false", "VIEWER, VIEWER, true"
    })
    void shouldIncludeTheRolesWithLessAccess(final OrganizationRole role, final OrganizationRole other,
            final boolean includes) {
        // WHEN / THEN
        assertThat(role.includes(other)).as("%s includes %s", role, other).isEqualTo(includes);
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
                    .containsExactly("owner", "admin", "editor", "viewer");
        }

        @Test
        void shouldRefuseAnUnknownValue() {
            // WHEN / THEN
            assertThatThrownBy(() -> OrganizationRole.of("billing")).as("unknown role")
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("billing");
        }
    }
}

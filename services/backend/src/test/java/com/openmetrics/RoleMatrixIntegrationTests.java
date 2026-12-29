package com.openmetrics;

import static com.openmetrics.organizations.OrganizationRole.ADMIN;
import static com.openmetrics.organizations.OrganizationRole.EDITOR;
import static com.openmetrics.organizations.OrganizationRole.OWNER;
import static com.openmetrics.organizations.OrganizationRole.VIEWER;
import static org.assertj.core.api.Assertions.assertThat;

import com.openmetrics.organizations.OrganizationRole;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;

/**
 * The role matrix (docs/ARCHITECTURE.md sections C4 and 8.1; contracts/openapi.yaml, "Authorization"): every operation
 * of the contract, sent by a member of each role, gets the answer {@link #ACCESS} expects, so a new role or a changed
 * check cannot widen access by accident.
 *
 * <p>{@link #ACCESS} must name every operation, and must agree with the contract's {@code x-required-role} and
 * {@code x-others-role}: a new operation fails {@link #shouldHaveAnEntryForEveryOperation()} until it gets one.
 *
 * <p>Each operation runs against fresh data of organization A (see {@link ContractOperationsIntegrationTest}), all
 * of it saved by A's owner. Members of A with each role send the request, from the least to the most access:
 * <ul>
 *   <li>a role below the operation's role gets {@code 403 forbidden} as problem details, and nothing changes;</li>
 *   <li>a role with enough access gets the status A's owner gets. A write changes A's data, so each further role that
 *       may send it gets fresh data.</li>
 * </ul>
 * What another member saved needs the operation's {@code x-others-role} when it has one. Members may still change
 * what they saved themselves; the tests of each module cover that.
 */
class RoleMatrixIntegrationTests extends ContractOperationsIntegrationTest {

    /** The member roles from the least to the most access. */
    private static final List<OrganizationRole> ROLES = List.of(VIEWER, EDITOR, ADMIN, OWNER);

    /**
     * Who may send an operation.
     *
     * @param required the contract's {@code x-required-role}: {@code self}, {@code anyone} or a member role
     * @param role the lowest member role that may send it on what another member saved, or {@code null} for
     *     {@code self} and {@code anyone}, which every role may send
     * @param others the contract's {@code x-others-role}, or {@code null}
     */
    private record Access(String required, @Nullable OrganizationRole role, @Nullable OrganizationRole others) {

        static Access self() {
            return new Access("self", null, null);
        }

        static Access anyone() {
            return new Access("anyone", null, null);
        }

        static Access member(final OrganizationRole role) {
            return new Access(role.value(), role, null);
        }

        static Access member(final OrganizationRole role, final OrganizationRole others) {
            return new Access(role.value(), others, others);
        }

        boolean allows(final OrganizationRole member) {
            return role == null || ROLES.indexOf(member) >= ROLES.indexOf(role);
        }
    }

    /** Every operation of the contract, by operationId. */
    private static final Map<String, Access> ACCESS = Map.ofEntries(
            Map.entry("getMe", Access.self()),
            Map.entry("updateMe", Access.self()),
            Map.entry("acceptTerms", Access.self()),
            Map.entry("deleteMe", Access.self()),
            Map.entry("listOrganizations", Access.self()),
            Map.entry("createOrganization", Access.self()),
            Map.entry("listSessions", Access.self()),
            Map.entry("endSessions", Access.self()),
            Map.entry("endSession", Access.self()),
            Map.entry("getOrganization", Access.member(VIEWER)),
            Map.entry("updateOrganization", Access.member(OWNER)),
            Map.entry("deleteOrganization", Access.member(OWNER)),
            Map.entry("listSites", Access.member(VIEWER)),
            Map.entry("createSite", Access.member(ADMIN)),
            Map.entry("getSite", Access.member(VIEWER)),
            Map.entry("updateSite", Access.member(ADMIN)),
            Map.entry("deleteSite", Access.member(OWNER)),
            Map.entry("getSitePrivacy", Access.member(VIEWER)),
            Map.entry("updateSitePrivacy", Access.member(ADMIN)),
            Map.entry("listHostnames", Access.member(VIEWER)),
            Map.entry("addHostname", Access.member(ADMIN)),
            Map.entry("removeHostname", Access.member(ADMIN)),
            Map.entry("listTrackingKeys", Access.member(VIEWER)),
            Map.entry("listEnvironments", Access.member(VIEWER)),
            Map.entry("createEnvironment", Access.member(ADMIN)),
            Map.entry("updateEnvironment", Access.member(ADMIN)),
            Map.entry("deleteEnvironment", Access.member(ADMIN)),
            Map.entry("rotateTrackingKey", Access.member(ADMIN)),
            Map.entry("getInstallation", Access.member(VIEWER)),
            Map.entry("getStatsAggregate", Access.member(VIEWER)),
            Map.entry("getStatsTimeseries", Access.member(VIEWER)),
            Map.entry("getStatsBreakdown", Access.member(VIEWER)),
            Map.entry("getStatsEvents", Access.member(VIEWER)),
            Map.entry("getStatsPages", Access.member(VIEWER)),
            Map.entry("getStatsRealtime", Access.member(VIEWER)),
            Map.entry("getStatsLive", Access.member(VIEWER)),
            Map.entry("getStatsConversions", Access.member(VIEWER)),
            Map.entry("getStatsRevenue", Access.member(VIEWER)),
            Map.entry("getReportResults", Access.member(VIEWER)),
            Map.entry("previewReport", Access.member(VIEWER)),
            Map.entry("getStatsFunnel", Access.member(VIEWER)),
            Map.entry("listGoals", Access.member(VIEWER)),
            Map.entry("createGoal", Access.member(EDITOR)),
            Map.entry("updateGoal", Access.member(EDITOR)),
            Map.entry("deleteGoal", Access.member(EDITOR)),
            Map.entry("listFunnels", Access.member(VIEWER)),
            Map.entry("createFunnel", Access.member(EDITOR)),
            Map.entry("updateFunnel", Access.member(EDITOR)),
            Map.entry("deleteFunnel", Access.member(EDITOR)),
            Map.entry("listAnnotations", Access.member(VIEWER)),
            Map.entry("createAnnotation", Access.member(VIEWER)),
            Map.entry("updateAnnotation", Access.member(VIEWER, EDITOR)),
            Map.entry("deleteAnnotation", Access.member(VIEWER, EDITOR)),
            Map.entry("listReports", Access.member(VIEWER)),
            Map.entry("createReport", Access.member(VIEWER)),
            Map.entry("getReport", Access.member(VIEWER)),
            Map.entry("updateReport", Access.member(VIEWER, EDITOR)),
            Map.entry("deleteReport", Access.member(VIEWER, EDITOR)),
            Map.entry("listReportSchedules", Access.member(EDITOR)),
            Map.entry("createReportSchedule", Access.member(EDITOR)),
            Map.entry("updateReportSchedule", Access.member(EDITOR)),
            Map.entry("deleteReportSchedule", Access.member(EDITOR)),
            Map.entry("confirmReportEmails", Access.anyone()),
            Map.entry("unsubscribeReportEmails", Access.anyone()),
            Map.entry("listSharedLinks", Access.member(ADMIN)),
            Map.entry("createSharedLink", Access.member(ADMIN)),
            Map.entry("revokeSharedLink", Access.member(ADMIN)),
            Map.entry("describeSharedDashboard", Access.anyone()),
            Map.entry("viewSharedDashboard", Access.anyone()),
            Map.entry("listSegments", Access.member(VIEWER)),
            Map.entry("createSegment", Access.member(VIEWER)),
            Map.entry("deleteSegment", Access.member(VIEWER, EDITOR)),
            Map.entry("listDiagnostics", Access.member(VIEWER)),
            Map.entry("listEvents", Access.member(VIEWER)),
            Map.entry("streamEvents", Access.member(VIEWER)),
            Map.entry("listEventSchemas", Access.member(VIEWER)),
            Map.entry("createEventSchema", Access.member(ADMIN)),
            Map.entry("getEventSchema", Access.member(VIEWER)),
            Map.entry("updateEventSchema", Access.member(ADMIN)),
            Map.entry("deleteEventSchema", Access.member(ADMIN)),
            Map.entry("listEventSchemaVersions", Access.member(VIEWER)),
            Map.entry("getEventSchemaVersion", Access.member(VIEWER)),
            Map.entry("listObservedEvents", Access.member(VIEWER)),
            Map.entry("getObservedEvent", Access.member(VIEWER)),
            Map.entry("getDataQuality", Access.member(VIEWER)),
            Map.entry("listTrafficSpikes", Access.member(VIEWER)),
            Map.entry("getUsage", Access.member(VIEWER)),
            Map.entry("getQuota", Access.member(VIEWER)),
            Map.entry("getBilling", Access.member(VIEWER)),
            Map.entry("createCheckoutSession", Access.member(OWNER)),
            Map.entry("createPortalSession", Access.member(OWNER)),
            Map.entry("listInvoices", Access.member(OWNER)),
            Map.entry("listPublicPlans", Access.anyone()),
            Map.entry("listNotifications", Access.self()),
            Map.entry("markNotificationsRead", Access.self()),
            Map.entry("getNotificationSettings", Access.self()),
            Map.entry("updateNotificationSettings", Access.self()),
            Map.entry("listAlertRules", Access.member(VIEWER)),
            Map.entry("createAlertRule", Access.member(EDITOR)),
            Map.entry("deleteAlertRule", Access.member(EDITOR)),
            Map.entry("receiveStripeEvent", Access.anyone()),
            Map.entry("receiveEmailEvent", Access.anyone()),
            Map.entry("listApiKeys", Access.member(VIEWER)),
            Map.entry("createApiKey", Access.member(ADMIN)),
            Map.entry("revokeApiKey", Access.member(ADMIN)),
            Map.entry("rotateApiKey", Access.member(ADMIN)),
            Map.entry("listAuditRecords", Access.member(ADMIN)),
            Map.entry("listSupportGrants", Access.member(ADMIN)),
            Map.entry("createSupportGrant", Access.member(OWNER)),
            Map.entry("revokeSupportGrant", Access.member(OWNER)),
            Map.entry("listSuspensions", Access.member(VIEWER)),
            Map.entry("createDeletionRequest", Access.member(ADMIN)),
            Map.entry("listDeletionRequests", Access.member(VIEWER)),
            Map.entry("getDeletionRequest", Access.member(VIEWER)),
            Map.entry("createExport", Access.member(ADMIN)),
            Map.entry("listExports", Access.member(ADMIN)),
            Map.entry("getExport", Access.member(ADMIN)),
            Map.entry("deleteExport", Access.member(ADMIN)),
            Map.entry("createExportSchedule", Access.member(ADMIN)),
            Map.entry("listExportSchedules", Access.member(ADMIN)),
            Map.entry("deleteExportSchedule", Access.member(ADMIN)),
            Map.entry("createImport", Access.member(ADMIN)),
            Map.entry("listImports", Access.member(ADMIN)),
            Map.entry("getImport", Access.member(ADMIN)),
            Map.entry("deleteImport", Access.member(ADMIN)),
            Map.entry("startImport", Access.member(ADMIN)),
            Map.entry("listMembers", Access.member(VIEWER)),
            Map.entry("updateMember", Access.member(ADMIN)),
            Map.entry("removeMember", Access.member(ADMIN)),
            Map.entry("leaveOrganization", Access.member(VIEWER)),
            Map.entry("listInvitations", Access.member(ADMIN)),
            Map.entry("createInvitation", Access.member(ADMIN)),
            Map.entry("revokeInvitation", Access.member(ADMIN)),
            Map.entry("resendInvitation", Access.member(ADMIN)),
            Map.entry("describeInvitation", Access.self()),
            Map.entry("acceptInvitation", Access.self()));

    @Test
    void shouldHaveAnEntryForEveryOperation() throws IOException {
        // GIVEN
        final Set<String> inContract = new TreeSet<>(operations().stream().map(Operation::id).toList());

        // THEN
        assertThat(new TreeSet<>(ACCESS.keySet()))
                .as("operations with an entry here; add one for each new operation of contracts/openapi.yaml")
                .isEqualTo(inContract);
    }

    @Test
    void shouldAgreeWithTheContract() throws IOException {
        // GIVEN
        final List<Operation> operations = operations();

        // WHEN
        final Map<String, String> inContract = operations.stream().collect(Collectors.toMap(Operation::id,
                operation -> operation.requiredRole() + " " + operation.othersRole()));
        final Map<String, String> here = ACCESS.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> entry.getValue().required() + " "
                        + (entry.getValue().others() == null ? null : entry.getValue().others().value())));

        // THEN
        assertThat(here).as("x-required-role and x-others-role of each operation").isEqualTo(inContract);
    }

    @Test
    void shouldGiveEachRoleMoreThanTheOneBelow() {
        // GIVEN
        final Map<OrganizationRole, Long> allowed = ROLES.stream().collect(Collectors.toMap(role -> role,
                role -> ACCESS.values().stream().filter(access -> access.allows(role)).count()));

        // THEN
        for (int i = 1; i < ROLES.size(); i++) {
            assertThat(allowed.get(ROLES.get(i))).as("operations %s may send, more than %s", ROLES.get(i),
                    ROLES.get(i - 1)).isGreaterThan(allowed.get(ROLES.get(i - 1)));
        }
    }

    @TestFactory
    Stream<DynamicTest> shouldAnswerEachRoleAsTheMatrixSays() throws IOException {
        return operations().stream()
                .filter(operation -> ACCESS.containsKey(operation.id()) && CASES.containsKey(operation.id()))
                .filter(operation -> CASES.get(operation.id()).pending() == null)
                .map(operation -> DynamicTest.dynamicTest(
                        operation.id() + " (" + operation.method() + " " + operation.template() + ")",
                        () -> check(operation, CASES.get(operation.id()), ACCESS.get(operation.id()))));
    }

    private void check(final Operation operation, final Case testCase, final Access access)
            throws IOException, InterruptedException {
        Fixture fixture = fixture();
        boolean changed = false;
        for (final OrganizationRole role : ROLES) {
            final boolean allowed = access.allows(role);
            if (allowed && changed && !"GET".equals(operation.method())) {
                // GIVEN fresh data, since the last allowed request changed A's data
                fixture = fixture();
            }
            final String path = path(operation.template(), fixture)
                    + (testCase.query() == null ? "" : "?" + testCase.query());
            final @Nullable String body = testCase.body() == null ? null : testCase.body().apply(fixture);
            final String label = operation.method() + " " + path + " by " + role.value();
            final String token = role == OWNER ? fixture.owner() : member(fixture, role);
            final String before = stateOf(fixture);

            // WHEN
            final HttpResponse<String> response = send(operation.method(), path, token, body);

            // THEN
            if (allowed) {
                final int expected = testCase.ownerStatus() != null
                        ? testCase.ownerStatus() : operation.successStatus();
                assertThat(response.statusCode()).as("status code of %s (%s)", label, response.body())
                        .isEqualTo(expected);
                changed = true;
            } else {
                assertThat(response.statusCode()).as("status code of %s (%s)", label, response.body())
                        .isEqualTo(403);
                assertThat(response.headers().firstValue("Content-Type")).as("content type of %s", label)
                        .hasValue("application/problem+json");
                final JsonNode problem = json(response);
                assertThat(problem.path("code").asString()).as("reason code of %s", label).isEqualTo("forbidden");
                assertThat(problem.path("request_id").asString()).as("request_id of %s", label)
                        .isEqualTo(requestId(response));
                assertThat(stateOf(fixture)).as("A's data after %s", label).isEqualTo(before);
            }
        }
    }

    /** Signs up a new user, makes them a member of A with the role and returns their access token. */
    private String member(final Fixture fixture, final OrganizationRole role) throws IOException, InterruptedException {
        final String subject = role.value() + "-" + UUID.randomUUID();
        final String token = signedUp(subject, "Member " + role.value());
        final HttpResponse<String> me = send("GET", "/api/v1/me", token, null);
        assertThat(me.statusCode()).as("status code of the %s's profile", role.value()).isEqualTo(200);
        jdbc.update("INSERT INTO memberships (organization_id, user_id, role) VALUES (?::uuid, ?::uuid, ?)",
                fixture.organization(), Objects.requireNonNull(json(me).get("id")).asString(), role.value());
        return token;
    }
}

package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;

/**
 * Tenant isolation and credentials for every operation of {@code contracts/openapi.yaml} (docs/ARCHITECTURE.md
 * sections 10.2, 15.1 and 16): a user of another organization and a public tracking key must be refused, and
 * neither may change anything.
 *
 * <p>Each operation runs against fresh data: organization A (its owner and a site with two hostnames) and an
 * unrelated user B with their own personal organization. Then:
 * <ol>
 *   <li>B sends the request: {@code 403 forbidden} or {@code 404 not_found} as problem details with the request's
 *       {@code request_id}, for operations on A's organization or site. For operations on the caller's own account,
 *       B gets their own data and nothing of A's.</li>
 *   <li>A's site's tracking key is sent as the bearer token: {@code 401 unauthenticated}.</li>
 *   <li>B's secret API key with {@code stats:read} and {@code schemas:read} is sent: {@code 404 not_found} for the operations that accept API
 *       keys (the contract's {@code apiKey} scheme), {@code 401 unauthenticated} for all others. So is A's own key
 *       for the operations that do not accept keys.</li>
 *   <li>A's data is read back: unchanged by all of them.</li>
 *   <li>A's owner sends the same request and gets the contract's success status. This shows the refusals came from
 *       authorization, not from an invalid request. For the operations that accept API keys, A's key gets the same
 *       status.</li>
 * </ol>
 *
 * <p>The cases come from {@link ContractOperationsIntegrationTest}, which fails for an operation without one.
 */
class TenantIsolationIntegrationTests extends ContractOperationsIntegrationTest {

    @TestFactory
    Stream<DynamicTest> shouldIsolateEveryOperation() throws IOException {
        return operations().stream()
                .filter(operation -> CASES.containsKey(operation.id()))
                .map(operation -> DynamicTest.dynamicTest(
                        operation.id() + " (" + operation.method() + " " + operation.template() + ")",
                        () -> check(operation, CASES.get(operation.id()))));
    }

    private void check(final Operation operation, final Case testCase) throws IOException, InterruptedException {
        // GIVEN
        final Fixture fixture = fixture();
        final String path = path(operation.template(), fixture)
                + (testCase.query() == null ? "" : "?" + testCase.query());
        final @Nullable String body = testCase.body() == null ? null : testCase.body().apply(fixture);
        final String label = operation.method() + " " + path;
        final String before = stateOf(fixture);

        if (testCase.pending() != null) {
            if (isServed(operation)) {
                fail("%s is served now: replace its pending case (%s) with a valid request", label,
                        testCase.pending());
            }
            for (final String token : List.of(fixture.other(), fixture.trackingKey(), fixture.otherStatsKey(), fixture.owner())) {
                final HttpResponse<String> response = send(operation.method(), path, token, body);
                assertThat(response.statusCode()).as("status code of the pending %s", label).isIn(401, 404);
            }
            assertThat(stateOf(fixture)).as("A's data after %s", label).isEqualTo(before);
            return;
        }

        assertThat(isServed(operation)).as("%s is mapped by a controller", label).isTrue();

        // WHEN another organization's user sends the request
        final HttpResponse<String> byOther = send(operation.method(), path, fixture.other(), body);

        // THEN
        if (testCase.scope() == Scope.TENANT) {
            assertRefused(byOther, label);
        } else {
            if (testCase.ownerStatus() != null) {
                assertThat(byOther.statusCode()).as("status code of %s by another user", label)
                        .isEqualTo(testCase.ownerStatus());
            } else {
                assertThat(byOther.statusCode()).as("status code of %s by another user", label).isLessThan(500);
            }
            assertThat(byOther.body()).as("response of %s by another user", label)
                    .doesNotContain(fixture.ownerId(), fixture.ownerEmail(), fixture.organization(), fixture.site());
        }
        assertThat(stateOf(fixture)).as("A's data after %s by another user", label).isEqualTo(before);

        // WHEN the site's tracking key is sent as the bearer token
        final HttpResponse<String> byKey = send(operation.method(), path, fixture.trackingKey(), body);

        // THEN
        assertThat(byKey.statusCode()).as("status code of %s with a tracking key", label).isEqualTo(401);
        assertThat(json(byKey).path("code").asString()).as("reason code of %s with a tracking key", label)
                .isEqualTo("unauthenticated");
        assertThat(json(byKey).path("request_id").asString()).as("request_id of %s with a tracking key", label)
                .isEqualTo(requestId(byKey));
        assertThat(stateOf(fixture)).as("A's data after %s with a tracking key", label).isEqualTo(before);

        // WHEN another organization's API key with the read scopes is sent, and A's own key where keys are not accepted
        final HttpResponse<String> byOtherApiKey = send(operation.method(), path, fixture.otherStatsKey(), body);

        // THEN
        assertThat(byOtherApiKey.statusCode()).as("status code of %s with B's API key (%s)", label,
                byOtherApiKey.body()).isEqualTo(operation.acceptsApiKey() ? 404 : 401);
        assertThat(json(byOtherApiKey).path("code").asString()).as("reason code of %s with B's API key", label)
                .isEqualTo(operation.acceptsApiKey() ? "not_found" : "unauthenticated");
        if (!operation.acceptsApiKey()) {
            final HttpResponse<String> byOwnApiKey = send(operation.method(), path, fixture.statsKey(), body);
            assertThat(byOwnApiKey.statusCode()).as("status code of %s with A's API key", label).isEqualTo(401);
        }
        assertThat(stateOf(fixture)).as("A's data after %s with API keys", label).isEqualTo(before);

        // WHEN A's owner sends the same request
        final HttpResponse<String> byOwner = send(operation.method(), path, fixture.owner(), body);

        // THEN
        final int expected = testCase.ownerStatus() != null ? testCase.ownerStatus() : operation.successStatus();
        assertThat(byOwner.statusCode()).as("status code of %s by A's owner (%s)", label, byOwner.body())
                .isEqualTo(expected);
        if (operation.acceptsApiKey()) {
            final HttpResponse<String> byOwnApiKey = send(operation.method(), path, fixture.statsKey(), body);
            assertThat(byOwnApiKey.statusCode()).as("status code of %s with A's API key (%s)", label,
                    byOwnApiKey.body()).isEqualTo(expected);
        }
    }

    private static void assertRefused(final HttpResponse<String> response, final String label) {
        assertThat(response.statusCode()).as("status code of %s by another user (%s)", label, response.body())
                .isIn(403, 404);
        assertThat(response.headers().firstValue("Content-Type")).as("content type of %s", label)
                .hasValue("application/problem+json");
        final JsonNode problem = json(response);
        assertThat(problem.path("code").asString()).as("reason code of %s by another user", label)
                .isEqualTo(response.statusCode() == 403 ? "forbidden" : "not_found");
        assertThat(problem.path("request_id").asString()).as("request_id of %s by another user", label)
                .isEqualTo(requestId(response));
    }
}

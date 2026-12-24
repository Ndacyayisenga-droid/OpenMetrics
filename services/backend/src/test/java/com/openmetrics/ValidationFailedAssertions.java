package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks a {@code validation_failed} body against {@code FieldError} in contracts/problem-details.schema.json: an
 * {@code errors} array of at most 100 entries, each with a pointer to the body, a query, header or path parameter, a
 * reason code and a detail within their limits (issue #148).
 */
public final class ValidationFailedAssertions {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ValidationFailedAssertions() {
    }

    /**
     * Asserts that the body is a {@code validation_failed} problem with a well-formed {@code errors} array listing at
     * least one field.
     *
     * @param body the response body
     * @return the {@code errors} array, for further checks
     */
    public static JsonNode assertValidationFailed(final String body) {
        final JsonNode problem = JSON.readTree(body);
        assertThat(problem.path("code").asString()).as("code").isEqualTo("validation_failed");
        final JsonNode errors = problem.get("errors");
        assertThat(errors).as("errors of %s", body).isNotNull();
        assertThat(errors.isArray()).as("errors is an array").isTrue();
        assertThat(errors.size()).as("number of errors").isBetween(1, 100);
        for (final JsonNode error : errors) {
            assertThat(error.path("pointer").asString()).as("pointer of %s", error)
                    .hasSizeLessThanOrEqualTo(300)
                    .matches("^(|/.*|#/(query|header|path)/.+)$");
            assertThat(error.path("code").asString()).as("code of %s", error)
                    .hasSizeLessThanOrEqualTo(64)
                    .matches("^[a-z][a-z0-9]*(_[a-z0-9]+)*$");
            if (error.has("detail")) {
                assertThat(error.get("detail").asString()).as("detail of %s", error).hasSizeLessThanOrEqualTo(500);
            }
            assertThat(error.propertyNames()).as("members of %s", error)
                    .isSubsetOf("pointer", "code", "detail");
        }
        return errors;
    }
}

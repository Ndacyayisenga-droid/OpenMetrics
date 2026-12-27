package com.openmetrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.web.bind.MissingServletRequestParameterException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

class ApiExceptionHandlerTests {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void shouldAnswerValidationErrorsWithValidationFailed() {
        // WHEN
        final ResponseEntity<ProblemDetail> response =
                handler.parametersInvalid(new jakarta.validation.ConstraintViolationException(java.util.Set.of()));

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        assertThat(response.getHeaders().getContentType()).as("content type").isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getType()).as("type")
                .isEqualTo(URI.create("https://docs.open-metrics.com/problems/validation_failed"));
        assertThat(problem.getTitle()).as("title").isEqualTo("Request has invalid fields");
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "validation_failed")
                .containsEntry("errors", List.of());
    }

    @Test
    void shouldAnswerUnreadableBodiesWithBadRequest() {
        // GIVEN
        final HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("invalid JSON", new MockHttpInputMessage(new byte[0]));

        // WHEN
        final ResponseEntity<ProblemDetail> response = handler.badRequest(exception);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(400);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getType()).as("type").isEqualTo(URI.create("https://docs.open-metrics.com/problems/bad_request"));
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "bad_request");
    }

    @Test
    void shouldAnswerAValueOutsideAnEnumerationWithTheMembersPointer() {
        // GIVEN
        final InvalidFormatException invalid = InvalidFormatException.from(null, "not a state", "WAITING_LONG",
                Thread.State.class);
        invalid.prependPath(new Object(), "reporting_currency");
        final HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("invalid value", invalid, new MockHttpInputMessage(new byte[0]));

        // WHEN
        final ResponseEntity<ProblemDetail> response = handler.badRequest(exception);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "validation_failed")
                .containsEntry("errors", List.of(new FieldError("/reporting_currency", "invalid_format",
                        "Has a value that is not allowed.")));
    }

    @Test
    void shouldAnswerAnUnknownMemberWithItsPointer() {
        // GIVEN a member "nmae" in the second step of a funnel
        final UnrecognizedPropertyException unknown = new UnrecognizedPropertyException(null, "unknown member",
                null, Object.class, "nmae", List.of());
        unknown.prependPath(new Object(), "nmae");
        unknown.prependPath(new Object(), 1);
        unknown.prependPath(new Object(), "steps");
        final HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("unknown member", unknown, new MockHttpInputMessage(new byte[0]));

        // WHEN
        final ResponseEntity<ProblemDetail> response = handler.badRequest(exception);

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "validation_failed")
                .containsEntry("errors", List.of(new FieldError("/steps/1/nmae", "unknown_member",
                        "Is not a member of this request body.")));
    }

    @Test
    void shouldAnswerAMissingQueryParameterWithItsPointer() {
        // WHEN
        final ResponseEntity<ProblemDetail> response =
                handler.parameterMissing(new MissingServletRequestParameterException("dimension", "Dimension"));

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "validation_failed")
                .containsEntry("errors", List.of(new FieldError("#/query/dimension", "required",
                        "dimension is required.")));
    }
}

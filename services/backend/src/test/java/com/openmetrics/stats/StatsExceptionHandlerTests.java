package com.openmetrics.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

class StatsExceptionHandlerTests {

    private final StatsExceptionHandler handler = new StatsExceptionHandler();

    private static ProblemDetail body(final ResponseEntity<ProblemDetail> response) {
        assertThat(response.getHeaders().getContentType()).as("content type")
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        final ProblemDetail problem = response.getBody();
        assertThat(problem).as("body").isNotNull();
        return problem;
    }

    @Test
    void shouldAnswerAnUnknownEnvironmentWithNotFound() {
        // WHEN
        final ResponseEntity<ProblemDetail> response =
                handler.environmentNotFound(new EnvironmentNotFoundException());

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(404);
        assertThat(body(response).getProperties()).as("extension members").containsEntry("code", "not_found");
    }

    @Test
    void shouldAnswerAnExpensiveQueryWithUnprocessable() {
        // WHEN
        final ResponseEntity<ProblemDetail> response =
                handler.tooExpensive(new QueryTooExpensiveException(new SQLException("too many rows", "", 158)));

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(422);
        final ProblemDetail problem = body(response);
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "query_too_expensive");
        assertThat(problem.getTitle()).as("title").isEqualTo("Query exceeds the cost limit");
    }

    @Test
    void shouldAnswerAnUnavailableDatabaseWithRetryAfter() {
        // WHEN
        final ResponseEntity<ProblemDetail> response =
                handler.unavailable(new DataAccessResourceFailureException("connection refused"));

        // THEN
        assertThat(response.getStatusCode().value()).as("status").isEqualTo(503);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).as("retry after").isEqualTo("5");
        final ProblemDetail problem = body(response);
        assertThat(problem.getProperties()).as("extension members").containsEntry("code", "service_unavailable");
        assertThat(problem.getDetail()).as("detail").doesNotContain("connection refused");
    }
}

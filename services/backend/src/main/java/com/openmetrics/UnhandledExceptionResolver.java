package com.openmetrics;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.DisconnectedClientHelper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers an exception that no handler took with {@code 500 internal_error} as problem details, with the request's
 * {@code request_id}, instead of Spring Boot's default error body ({@code {timestamp, status, error, path}}).
 *
 * <p>It is the last resolver of Spring MVC's chain ({@link UnhandledExceptionConfiguration}): the module exception
 * handlers, {@code @ResponseStatus} exceptions and Spring's own errors (such as {@code 405} or {@code 415}) are
 * resolved before it, as they were. It is not a bean, because the dispatcher would also use a resolver bean on its
 * own, in no defined order. It leaves alone what is not an error of this service: Spring Security's
 * exceptions, which its filters turn into {@code 401} or {@code 403}; a client that went away; and a response that
 * was sent already.
 *
 * <p>The exception is logged at ERROR, which reports it to error tracking with the request ID
 * ({@code ErrorTrackingAppender}), as the servlet container's log of an unhandled exception did. The answer never
 * contains the exception's message, which may hold data of the request.
 */
final class UnhandledExceptionResolver implements HandlerExceptionResolver {

    private static final Logger LOG = LoggerFactory.getLogger(UnhandledExceptionResolver.class);

    private final JsonMapper jsonMapper;

    UnhandledExceptionResolver(final JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    public @Nullable ModelAndView resolveException(final HttpServletRequest request, final HttpServletResponse response,
            final @Nullable Object handler, final Exception exception) {
        if (exception instanceof AccessDeniedException || exception instanceof AuthenticationException) {
            return null;
        }
        if (DisconnectedClientHelper.isClientDisconnectedException(exception)) {
            return new ModelAndView();
        }
        if (response.isCommitted()) {
            return null;
        }
        LOG.error("Unhandled exception in a request", exception);
        final ProblemDetail problem = Problems.of(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "Internal error",
                "An unexpected error occurred. Try again; if it persists, quote the request_id when you contact support.");
        try {
            response.resetBuffer();
            write(response, problem);
        } catch (final IOException | RuntimeException failure) {
            LOG.warn("Could not write the internal_error answer: {}", failure.getClass().getName());
        }
        return new ModelAndView();
    }

    private void write(final HttpServletResponse response, final ProblemDetail problem) throws IOException {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", Objects.requireNonNull(problem.getType()).toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        body.put("detail", problem.getDetail());
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}

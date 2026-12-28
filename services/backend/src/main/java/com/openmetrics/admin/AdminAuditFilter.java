package com.openmetrics.admin;

import com.openmetrics.Problems;
import com.openmetrics.RequestIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records every Admin API call in {@code admin_audit} ({@link AdminAudit}). Runs in the Admin API's security chain
 * right after the token is read, so it knows the staff member, and before access is decided, so refused calls are
 * recorded too. The row is written before the call runs: if it cannot be, the call is refused with {@code 503}, so no
 * call runs unaudited. Calls whose token is invalid never get here; the chain's entry point records those
 * ({@link #recordRefused}).
 *
 * <p>Not a bean: Spring Boot would register a bean filter for every request.
 */
final class AdminAuditFilter extends OncePerRequestFilter {

    /** The request attribute that marks a call as recorded. */
    static final String RECORDED = AdminAuditFilter.class.getName() + ".recorded";

    private static final Logger LOG = LoggerFactory.getLogger(AdminAuditFilter.class);

    private final AdminAudit audit;

    private final AdminProperties.Identity identity;

    private final JsonMapper jsonMapper;

    AdminAuditFilter(final AdminAudit audit, final AdminProperties.Identity identity, final JsonMapper jsonMapper) {
        this.audit = Objects.requireNonNull(audit, "audit must not be null");
        this.identity = Objects.requireNonNull(identity, "identity must not be null");
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final UUID id;
        try {
            id = audit.open(Staff.current(identity).orElse(null), request.getMethod(), request.getRequestURI(),
                    RequestIds.current().orElse(null));
        } catch (final DataAccessException exception) {
            LOG.error("Could not record an Admin API call; refusing it", exception);
            ProblemResponses.write(response, jsonMapper, Problems.of(HttpStatus.SERVICE_UNAVAILABLE,
                    "service_unavailable", "Service temporarily unavailable",
                    "The call could not be recorded. Try again."));
            return;
        }
        request.setAttribute(RECORDED, id);
        boolean failed = true;
        try {
            chain.doFilter(request, response);
            failed = false;
        } finally {
            complete(id, failed ? HttpStatus.INTERNAL_SERVER_ERROR.value() : response.getStatus(),
                    (AdminAudit.Description) request.getAttribute(AdminAudit.ATTRIBUTE));
        }
    }

    /**
     * Records a call refused before this filter ran, such as one with an invalid token; does nothing for a call it
     * recorded already.
     *
     * @param request the call
     * @param status the status it was refused with
     */
    void recordRefused(final HttpServletRequest request, final int status) {
        if (request.getAttribute(RECORDED) != null) {
            return;
        }
        try {
            final UUID id = audit.open(null, request.getMethod(), request.getRequestURI(),
                    RequestIds.current().orElse(null));
            request.setAttribute(RECORDED, id);
            audit.complete(id, status, null);
        } catch (final DataAccessException exception) {
            LOG.error("Could not record a refused Admin API call", exception);
        }
    }

    private void complete(final UUID id, final int status, final AdminAudit.@Nullable Description description) {
        try {
            audit.complete(id, status, description);
        } catch (final DataAccessException exception) {
            LOG.error("Could not complete the record {} of an Admin API call", id, exception);
        }
    }
}

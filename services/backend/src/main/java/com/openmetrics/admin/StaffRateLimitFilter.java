package com.openmetrics.admin;

import com.openmetrics.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses a staff member's request with {@code 429 rate_limited} once they are above their limit
 * ({@link StaffRateLimiter}). Runs after {@link AdminAuditFilter}, so a refused request is recorded with its status;
 * calls without a staff token pass on to be refused as unauthenticated.
 */
final class StaffRateLimitFilter extends OncePerRequestFilter {

    private final StaffRateLimiter limiter;

    private final AdminProperties.Identity identity;

    private final JsonMapper jsonMapper;

    StaffRateLimitFilter(final StaffRateLimiter limiter, final AdminProperties.Identity identity,
            final JsonMapper jsonMapper) {
        this.limiter = Objects.requireNonNull(limiter, "limiter must not be null");
        this.identity = Objects.requireNonNull(identity, "identity must not be null");
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final Optional<Staff> staff = Staff.current(identity);
        if (staff.isPresent()) {
            final StaffRateLimiter.Decision decision = limiter.hit(staff.get().subject());
            if (!decision.allowed()) {
                response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
                ProblemResponses.write(response, jsonMapper, Problems.of(HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                        "Too many requests", "Retry after " + decision.retryAfterSeconds() + " seconds."));
                return;
            }
        }
        chain.doFilter(request, response);
    }
}

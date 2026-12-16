package com.openelements.openmetrics;

import java.net.URI;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Builds RFC 9457 problem details with a reason code from {@code contracts/reason-codes.yaml}
 * (docs/ARCHITECTURE.md section 10.3, ADR 013): {@code type} is {@link #TYPE_BASE} followed by the
 * code, and the code is repeated in the {@code code} member. Within a request, {@code request_id} is the request's
 * identifier ({@link RequestIds}).
 */
public final class Problems {

    /** {@code type_base} of {@code contracts/reason-codes.yaml}. */
    public static final String TYPE_BASE = "https://docs.open-metrics.com/problems/";

    private Problems() {
    }

    /**
     * Creates problem details for a reason code.
     *
     * @param status the HTTP status, as listed for the code in the catalogue
     * @param code the reason code
     * @param title the code's title from the catalogue
     * @param detail an explanation of this occurrence; never contains personal data
     * @return the problem details
     */
    public static ProblemDetail of(final HttpStatus status, final String code, final String title, final String detail) {
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(detail, "detail must not be null");
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + code));
        problem.setTitle(title);
        problem.setProperty("code", code);
        RequestIds.current().ifPresent(id -> problem.setProperty("request_id", id));
        return problem;
    }
}

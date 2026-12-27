package com.openmetrics.identity;

import com.openmetrics.FieldError;
import com.openmetrics.Problems;
import com.openmetrics.identity.IdempotencyKeys.Claim;
import com.openmetrics.identity.IdempotencyKeys.Claimed;
import com.openmetrics.identity.IdempotencyKeys.Completed;
import com.openmetrics.identity.IdempotencyKeys.Reused;
import com.openmetrics.identity.IdempotencyKeys.Running;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Honours the {@code Idempotency-Key} header of Management API writes (contracts/openapi.yaml, "Idempotency").
 * A write repeated by the same user with the same key and the same request (method, path, query and body)
 * within 24 hours gets the first response again, with {@code Idempotency-Replayed: true}, and changes nothing.
 * The same key for a different request gets {@code 422 idempotency_key_reused}; a repeat while the first
 * request is still running gets {@code 409 idempotency_key_in_use}.
 *
 * <p>Creating and rotating an API key are left out: their responses carry the key's secret, which must not be
 * stored, so their {@code Idempotency-Key} header is ignored (the contract does not offer it for them).
 *
 * <p>Runs after Spring Security, so only authenticated requests get here. Every answer below 500 is stored,
 * except {@code 429}: a server error or a rate limit releases the key, so the request can be retried with it.
 */
@Component
class IdempotencyFilter extends OncePerRequestFilter {

    /** The header of the contract. */
    static final String HEADER = "Idempotency-Key";

    /** Marks a replayed response. */
    static final String REPLAYED = "Idempotency-Replayed";

    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");

    private static final Pattern KEY = Pattern.compile("^[\\x21-\\x7E]{1,255}$");

    /** The writes whose responses carry a secret: creating and rotating an API key. */
    private static final Pattern SECRET_RESPONSES =
            Pattern.compile("^/api/v1/organizations/[^/]+/api-keys(/[^/]+/rotate)?/?$");

    private final IdempotencyKeys keys;

    private final UserProfiles userProfiles;

    private final JsonMapper jsonMapper;

    IdempotencyFilter(final IdempotencyKeys keys, final UserProfiles userProfiles, final JsonMapper jsonMapper) {
        this.keys = Objects.requireNonNull(keys, "keys must not be null");
        this.userProfiles = Objects.requireNonNull(userProfiles, "userProfiles must not be null");
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return !WRITES.contains(request.getMethod()) || !request.getRequestURI().startsWith("/api/v1/")
                || request.getRequestURI().startsWith(IdentitySecurityConfiguration.PUBLIC_API)
                || request.getHeader(HEADER) == null
                || "POST".equals(request.getMethod()) && SECRET_RESPONSES.matcher(request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final String key = request.getHeader(HEADER);
        if (!KEY.matcher(key).matches()) {
            final ProblemDetail problem = Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, "validation_failed",
                    "Request has invalid fields", "The Idempotency-Key header is invalid.");
            problem.setProperty("errors", List.of(new FieldError("#/header/" + HEADER, FieldError.INVALID_FORMAT,
                    "Must be 1 to 255 visible ASCII characters, for example a UUID.")));
            write(response, problem);
            return;
        }
        final UUID userId;
        try {
            userId = userProfiles.current().id();
        } catch (final RuntimeException exception) {
            // No profile (for example an unverified email address): the endpoint answers with the reason.
            chain.doFilter(request, response);
            return;
        }
        final byte[] body = request.getInputStream().readAllBytes();
        final Claim claim = keys.claim(userId, key, fingerprint(request, body));
        switch (claim) {
            case Claimed claimed -> run(new CachedBodyRequest(request, body), response, chain, userId, key);
            case Running running -> write(response, Problems.of(HttpStatus.CONFLICT, "idempotency_key_in_use",
                    "A request with this idempotency key is still running",
                    "A request with this Idempotency-Key is still being processed. Try again shortly."));
            case Reused reused -> write(response, Problems.of(HttpStatus.UNPROCESSABLE_CONTENT,
                    "idempotency_key_reused", "Idempotency key was used for a different request",
                    "This Idempotency-Key was already used for a different request. Use a new key."));
            case Completed completed -> replay(response, completed);
        }
    }

    private void run(final HttpServletRequest request, final HttpServletResponse response, final FilterChain chain,
            final UUID userId, final String key) throws ServletException, IOException {
        final ContentCachingResponseWrapper recorded = new ContentCachingResponseWrapper(response);
        boolean stored = false;
        try {
            chain.doFilter(request, recorded);
            final int status = recorded.getStatus();
            if (status < 500 && status != HttpStatus.TOO_MANY_REQUESTS.value()) {
                keys.complete(userId, key, status, recorded.getContentType(), recorded.getHeader(HttpHeaders.LOCATION),
                        recorded.getContentAsByteArray());
                stored = true;
            }
        } finally {
            if (!stored) {
                keys.release(userId, key);
            }
            recorded.copyBodyToResponse();
        }
    }

    private static void replay(final HttpServletResponse response, final Completed completed) throws IOException {
        response.setStatus(completed.status());
        if (completed.contentType() != null) {
            response.setContentType(completed.contentType());
        }
        if (completed.location() != null) {
            response.setHeader(HttpHeaders.LOCATION, completed.location());
        }
        response.setHeader(REPLAYED, "true");
        final byte[] body = completed.body();
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    private void write(final HttpServletResponse response, final ProblemDetail problem) throws IOException {
        final Map<String, @Nullable Object> body = new LinkedHashMap<>();
        body.put("type", Objects.requireNonNull(problem.getType()).toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        body.put("detail", problem.getDetail());
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }

    /** SHA-256 of method, path, query and body. */
    private static byte[] fingerprint(final HttpServletRequest request, final byte[] body) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final String query = request.getQueryString();
            digest.update((request.getMethod() + ' ' + request.getRequestURI() + (query == null ? "" : '?' + query)
                    + '\n').getBytes(StandardCharsets.UTF_8));
            digest.update(body);
            return digest.digest();
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /** The request with its body read already, so the endpoint can read it again. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        CachedBodyRequest(final HttpServletRequest request, final byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            final ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {

                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(final byte[] buffer, final int offset, final int length) {
                    return in.read(buffer, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(final ReadListener listener) {
                    throw new UnsupportedOperationException("The body is already read");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            final String encoding = getCharacterEncoding();
            final Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}

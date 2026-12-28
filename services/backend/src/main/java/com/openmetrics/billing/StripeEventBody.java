package com.openmetrics.billing;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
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
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps the exact bytes of a Stripe webhook request: Stripe signs the body as sent, so the signature is checked against
 * those bytes, not against JSON read and written again. The body is read here, at most {@link #MAX_BYTES}, kept as the
 * request attribute {@link #ATTRIBUTE}, and replayed to the rest of the request's handling.
 */
@Component
@OnlyInRoles(Role.APP)
class StripeEventBody extends OncePerRequestFilter {

    /** The webhook's path. */
    static final String PATH = "/api/v1/public/billing/stripe-events";

    /** The request attribute that holds the body, a {@code byte[]}. */
    static final String ATTRIBUTE = StripeEventBody.class.getName() + ".body";

    /** The largest body kept; Stripe's events are far smaller. A larger body is cut off, so its signature fails. */
    static final int MAX_BYTES = 1024 * 1024;

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !PATH.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final byte[] body;
        try (InputStream in = request.getInputStream()) {
            body = in.readNBytes(MAX_BYTES);
        }
        request.setAttribute(ATTRIBUTE, body);
        chain.doFilter(new Replayed(request, body), response);
    }

    /**
     * The body kept for a request.
     *
     * @param request the request
     * @return its bytes, or null if the filter did not run
     */
    static byte @Nullable [] of(final HttpServletRequest request) {
        return request.getAttribute(ATTRIBUTE) instanceof final byte[] body ? body : null;
    }

    /** A request whose body is read from the kept bytes. */
    private static final class Replayed extends HttpServletRequestWrapper {

        private final byte[] body;

        Replayed(final HttpServletRequest request, final byte[] body) {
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
                    throw new UnsupportedOperationException("Asynchronous reads are not supported");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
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

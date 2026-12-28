package com.openmetrics.admin;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Problems;
import com.openmetrics.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.apache.catalina.connector.Connector;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Serves the Admin API on its own port ({@code openmetrics.admin.port}), which the public reverse proxy does not route
 * (docs/ARCHITECTURE.md section 10.1): adds a second connector to the embedded Tomcat, and answers {@code 404} for
 * every path under {@code /internal/} on any other port, and for every other path on the admin port, before Spring
 * Security or any controller sees the request. Only the health endpoints are served on both, for the container's
 * health check.
 */
@Component
@OnlyInRoles(Role.APP)
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class AdminServer extends OncePerRequestFilter implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    /** The paths of the Admin API. */
    static final String PATH = "/internal/admin/";

    private final Connector connector;

    private final JsonMapper jsonMapper;

    AdminServer(final AdminProperties properties, final JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
        connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
        connector.setPort(properties.port());
    }

    @Override
    public void customize(final TomcatServletWebServerFactory factory) {
        factory.addAdditionalConnectors(connector);
    }

    /**
     * The port the Admin API is served on: the configured one, or once the server runs the one it got for 0.
     *
     * @return the port
     */
    int port() {
        final int local = connector.getLocalPort();
        return local > 0 ? local : connector.getPort();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
            final FilterChain chain) throws ServletException, IOException {
        final String path = request.getRequestURI().substring(request.getContextPath().length());
        final boolean adminPort = request.getLocalPort() == port();
        final boolean adminPath = path.startsWith(PATH) || path.equals("/internal/admin");
        final boolean health = path.equals("/actuator/health") || path.startsWith("/actuator/health/");
        if (adminPort ? !adminPath && !health : path.startsWith("/internal/") || path.equals("/internal")) {
            final ProblemDetail problem = Problems.of(HttpStatus.NOT_FOUND, "unknown_endpoint", "Endpoint not found",
                    "No endpoint serves this path.");
            ProblemResponses.write(response, jsonMapper, problem);
            return;
        }
        chain.doFilter(request, response);
    }
}

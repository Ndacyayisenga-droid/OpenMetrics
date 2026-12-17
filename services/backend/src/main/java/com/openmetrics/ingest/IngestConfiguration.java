package com.openmetrics.ingest;

import com.openmetrics.EnabledForRoles;
import com.openmetrics.Role;
import jakarta.servlet.Filter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Spring configuration of the Ingest module. Loaded only in the roles that enable the module; it scans the
 * module's package, so the module's components load only in those roles too.
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan
@EnabledForRoles({Role.INGEST})
class IngestConfiguration {

    /**
     * The request attribute that keeps a request out of Tomcat's access log
     * ({@code server.tomcat.accesslog.condition-unless} in application.yaml).
     */
    static final String NO_ACCESS_LOG = "openmetrics.no-access-log";

    /**
     * Keeps every tracking request out of the access log, even when the access log is turned on, before any other
     * filter can refuse it (docs/ARCHITECTURE.md section 15.2).
     *
     * @return the filter for {@code /t/*}
     */
    @Bean
    FilterRegistrationBean<Filter> trackingAccessLogExclusion() {
        final FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response, chain) -> {
            request.setAttribute(NO_ACCESS_LOG, Boolean.TRUE);
            chain.doFilter(request, response);
        });
        registration.addUrlPatterns("/t/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}

package com.openmetrics.ingest;

import com.openmetrics.RequestIds;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * The security filter chain of the tracking endpoint ({@code /t/v1/**}).
 *
 * <p>Requests come from any website that embeds the tracker, so the chain allows cross-origin requests from every
 * origin (CORS) and exempts its path from CSRF checks: there is no session or cookie to protect, and a request is authorized by
 * its tracking key, not by who sends it. Which origins a key accepts is checked per site by
 * {@link TrackingController} ({@code origin_not_allowed}).
 *
 * <p>The tracker sends {@code text/plain} bodies, which browsers send without a preflight request. Preflights still
 * come from clients that send {@code application/json} or the {@code X-OM-Key} header, and are answered here.
 * No credentials are allowed, so the wildcard origin is valid.
 */
@Configuration(proxyBeanMethods = false)
class IngestSecurityConfiguration {

    /** The header that can carry the public tracking key instead of the {@code key} query parameter. */
    static final String KEY_HEADER = "X-OM-Key";

    @Bean
    @Order(2)
    SecurityFilterChain ingestSecurityFilterChain(final HttpSecurity http, final IngestProperties properties)
            throws Exception {
        final CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(CorsConfiguration.ALL));
        cors.setAllowedMethods(List.of(HttpMethod.POST.name()));
        cors.setAllowedHeaders(List.of(HttpHeaders.CONTENT_TYPE, KEY_HEADER));
        cors.setExposedHeaders(List.of(RequestIds.HEADER, HttpHeaders.RETRY_AFTER, TrackingController.RATE_LIMIT_LIMIT,
                TrackingController.RATE_LIMIT_REMAINING, TrackingController.RATE_LIMIT_RESET));
        cors.setAllowCredentials(false);
        cors.setMaxAge(properties.corsMaxAge());
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(TrackingController.PATH_PATTERN, cors);
        return http
                .securityMatcher(TrackingController.PATH_PATTERN)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .cors(c -> c.configurationSource(source))
                // Exempts exactly the Tracking API: a tracking request carries no cookie or session to protect.
                .csrf(csrf -> csrf.ignoringRequestMatchers(TrackingController.PATH_PATTERN))
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .anonymous(AbstractHttpConfigurer::disable)
                .build();
    }
}

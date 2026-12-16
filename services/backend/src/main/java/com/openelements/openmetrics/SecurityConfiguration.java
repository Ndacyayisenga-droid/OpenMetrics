package com.openelements.openmetrics;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The security filter chain for every request that no module claims, in every role.
 *
 * <p>Modules add their own, higher-priority chains for their paths: the identity module secures
 * {@code /api/**} with OIDC access tokens (roles {@code app} and {@code all}), and the ingest module opens
 * {@code /t/v1/**} to cross-origin requests without CSRF protection (roles {@code ingest} and {@code all}).
 * Everything else (the health endpoints and error pages) passes this chain without authentication. Without it, Spring Boot would protect every path with a
 * generated password, including {@code /api/**} in the {@code ingest} role, where the API is not
 * served and must answer {@code 404}.
 *
 * <p>The backend is a stateless API: no sessions, no login form. CSRF protection stays on here: no endpoint this
 * chain serves accepts writes, and the tracking endpoint, which must accept cross-site requests, has its own chain.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    SecurityFilterChain defaultSecurityFilterChain(final HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // In roles without the API, its paths answer 404 for every method; the API chain of the
                // identity module has its own CSRF handling.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }
}

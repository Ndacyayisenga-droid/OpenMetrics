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
 * {@code /api/**} with OIDC access tokens (roles {@code app} and {@code all}). Everything else (the
 * health endpoints, the Tracking API, which authenticates with its own keys, and error pages) passes
 * this chain without authentication. Without it, Spring Boot would protect every path with a
 * generated password, including {@code /api/**} in the {@code ingest} role, where the API is not
 * served and must answer {@code 404}.
 *
 * <p>The backend is a stateless API: no sessions, no cookies, no CSRF tokens, no login form.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    SecurityFilterChain defaultSecurityFilterChain(final HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }
}

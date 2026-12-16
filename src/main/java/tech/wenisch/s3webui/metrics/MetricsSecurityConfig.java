// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.metrics;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The scrape endpoint has its own stateless chain: no sign-in page, no session and no saved request.
 * It answers 404 unless metrics are enabled, and asks for a bearer token when one is configured.
 */
@Slf4j
@Configuration
public class MetricsSecurityConfig {

    static final String PATH = "/actuator/prometheus";

    @Bean
    @Order(1)
    public SecurityFilterChain metricsFilterChain(HttpSecurity http,
                                                  @Value("${app.metrics.enabled:false}") boolean enabled,
                                                  @Value("${app.metrics.token:}") String token) throws Exception {
        String expected = token == null ? "" : token.trim();
        if (enabled && expected.isEmpty()) {
            log.warn("Metrics are enabled without METRICS_TOKEN: anyone who can reach {} sees bucket and "
                    + "S3 key names.", PATH);
        }
        return http.securityMatcher(PATH)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .requestCache(cache -> cache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new AccessFilter(enabled, expected), AnonymousAuthenticationFilter.class)
                .build();
    }

    private static final class AccessFilter extends OncePerRequestFilter {

        private final boolean enabled;
        private final byte[] authorization;

        private AccessFilter(boolean enabled, String token) {
            this.enabled = enabled;
            this.authorization = token.isEmpty() ? null : ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (!enabled) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            if (authorization != null) {
                String given = request.getHeader(HttpHeaders.AUTHORIZATION);
                if (given == null || !MessageDigest.isEqual(authorization, given.getBytes(StandardCharsets.UTF_8))) {
                    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }
}

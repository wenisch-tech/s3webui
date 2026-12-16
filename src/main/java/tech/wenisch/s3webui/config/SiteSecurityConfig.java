// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Hosted sites: served without session or cookies, and sandboxed. Protected sites check a pass in the
 * address instead. Their pages share the address
 * of the application, so the sandbox is what keeps their scripts away from it.
 */
@Configuration
public class SiteSecurityConfig {

    /**
     * Gives every page an opaque origin. Adding {@code allow-same-origin} would let any published page
     * act as whoever is signed in, administrators included.
     */
    public static final String SANDBOX = "sandbox allow-scripts allow-forms allow-popups allow-modals "
            + "allow-downloads allow-top-navigation-by-user-activation";

    @Bean
    @Order(2)
    public SecurityFilterChain siteFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/sites/*/**")
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers.disable())
                .addFilterBefore(new SiteHeaders(), AnonymousAuthenticationFilter.class)
                .build();
    }

    private static final class SiteHeaders extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            response.setHeader("Content-Security-Policy", SANDBOX);
            // An opaque origin makes the site's own modules, fonts and fetches cross-origin. Without
            // credentials, so this exposes nothing that is not public already.
            response.setHeader("Access-Control-Allow-Origin", "*");
            response.setHeader("X-Content-Type-Options", "nosniff");
            // Unpublishing and new uploads take effect at once.
            response.setHeader("Cache-Control", "no-cache");
            if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) {
                response.setHeader("Allow", "GET, HEAD");
                response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
                return;
            }
            chain.doFilter(request, response);
        }
    }
}

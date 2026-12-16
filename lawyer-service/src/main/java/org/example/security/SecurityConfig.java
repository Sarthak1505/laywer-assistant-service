package org.example.security;

import org.example.config.AppProperties;
import org.example.constants.SecurityConstants;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * All access rules for the HTTP API, in one place.
 *
 *   /v1/admin/**   ROLE_ADMIN via "Authorization: Bearer <ADMIN_TOKEN>". Checked here, BEFORE the
 *                  request reaches the controller, and again by @PreAuthorize on the controller.
 *   /error         open, so Spring can render error responses
 *   anything else  denied (new endpoints are closed until a rule opens them)
 *
 * Planned: /webhook/whatsapp with Gupshup signature verification (LA-16).
 */
@Configuration
@EnableMethodSecurity   // turns on @PreAuthorize
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, AppProperties properties) throws Exception {
        String token = properties.admin() == null ? null : properties.admin().token();
        AdminTokenAuthenticationFilter adminTokenFilter = new AdminTokenAuthenticationFilter(token);

        return http
                // A JSON API called with a bearer token, not a browser with cookies: no CSRF risk,
                // no login form, no basic auth, no HTTP session
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(adminTokenFilter, AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(rules -> rules
                        // Spring's error page must stay reachable so error responses can be rendered
                        .requestMatchers("/error").permitAll()
                        // Every admin endpoint lives under /v1/admin. A new controller outside it is denied
                        // below, and AdminLawyerOnboardingIT.pathsWithoutARuleAreDenied checks that.
                        .requestMatchers("/v1/admin/**").hasRole(SecurityConstants.ADMIN)
                        .anyRequest().denyAll())
                .exceptionHandling(errors -> errors.authenticationEntryPoint(problem(adminTokenFilter)))
                .build();
    }

    /** What an unauthenticated caller gets: a short problem JSON, never details of the request. */
    private static AuthenticationEntryPoint problem(AdminTokenAuthenticationFilter adminTokenFilter) {
        return (request, response, exception) -> {
            HttpStatus status = adminTokenFilter.isEnabled() ? HttpStatus.UNAUTHORIZED : HttpStatus.SERVICE_UNAVAILABLE;
            String detail = adminTokenFilter.isEnabled()
                    ? "Missing or wrong bearer token in the Authorization header"
                    : "Admin API is disabled: set ADMIN_TOKEN to enable it";
            response.setStatus(status.value());
            if (status == HttpStatus.UNAUTHORIZED) {
                // RFC 6750: tells the caller which authentication scheme to use
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, SecurityConstants.WWW_AUTHENTICATE_VALUE);
            }
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getWriter().write("{\"status\":" + status.value() + ",\"title\":\"" + status.getReasonPhrase()
                    + "\",\"detail\":\"" + detail + "\"}");
        };
    }
}

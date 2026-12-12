package org.example.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.example.constants.SecurityConstants;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Turns "Authorization: Bearer <admin token>" into an authenticated "admin" with ROLE_ADMIN.
 * It only authenticates; it never rejects. Who may do what is decided by the SecurityFilterChain
 * rules and @PreAuthorize, so all access rules live in one place.
 *
 * Not a @Component on purpose: Spring Boot registers every Filter bean as a servlet filter,
 * so as a bean it would run twice (once in the servlet chain, once in Spring Security's).
 */
public class AdminTokenAuthenticationFilter extends OncePerRequestFilter {

    private final byte[] expectedToken;   // null = admin API disabled (no token configured)

    public AdminTokenAuthenticationFilter(String configuredToken) {
        this.expectedToken = configuredToken == null || configuredToken.isBlank()
                ? null
                : configuredToken.getBytes(StandardCharsets.UTF_8);
    }

    public boolean isEnabled() {
        return expectedToken != null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = bearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));
        // MessageDigest.isEqual takes the same time whatever the input, so the token can't be
        // guessed character by character from response times
        if (expectedToken != null && token != null
                && MessageDigest.isEqual(expectedToken, token.getBytes(StandardCharsets.UTF_8))) {
            var admin = new UsernamePasswordAuthenticationToken("admin", null,
                    List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_ADMIN)));
            SecurityContextHolder.getContext().setAuthentication(admin);
        }
        chain.doFilter(request, response);
    }

    /**
     * "Bearer abc123" -> "abc123". The scheme is case-insensitive (RFC 7235), so "bearer abc123"
     * works too. Anything else (missing header, "Basic ...", no token) -> null.
     */
    static String bearerToken(String authorizationHeader) {
        if (authorizationHeader == null) {
            return null;
        }
        String[] parts = authorizationHeader.trim().split("\\s+", 2);
        if (parts.length != 2 || !parts[0].equalsIgnoreCase(SecurityConstants.BEARER_SCHEME) || parts[1].isBlank()) {
            return null;
        }
        return parts[1].trim();
    }
}

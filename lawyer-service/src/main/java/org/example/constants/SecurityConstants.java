package org.example.constants;

/** Names and values used by the security setup (SecurityConfig, the token filter, @PreAuthorize). */
public final class SecurityConstants {

    private SecurityConstants() {
        // constants only
    }

    /** Role name as used in hasRole(...) and @PreAuthorize. */
    public static final String ADMIN = "ADMIN";

    /** The same role as a granted authority (Spring adds the ROLE_ prefix for hasRole). */
    public static final String ROLE_ADMIN = "ROLE_" + ADMIN;

    /** SpEL for @PreAuthorize on admin endpoints. A compile-time constant, so usable in annotations. */
    public static final String HAS_ROLE_ADMIN = "hasRole('" + ADMIN + "')";

    /** Authentication scheme in "Authorization: Bearer <token>" (RFC 6750). Matched case-insensitively. */
    public static final String BEARER_SCHEME = "Bearer";

    /** Sent in WWW-Authenticate on a 401, telling the caller which scheme to use. */
    public static final String WWW_AUTHENTICATE_VALUE = BEARER_SCHEME + " realm=\"lawyer-assistant\"";
}

package org.example.constants;

/**
 * URL paths of the HTTP API. Controllers map to these and SecurityConfig protects them, so
 * the two can never drift apart (a renamed controller path once fell outside its security rule).
 */
public final class ApiPaths {

    private ApiPaths() {
        // constants only
    }

    /** Version prefix: an incompatible change goes under /v2 while /v1 callers keep working. */
    public static final String V1 = "/v1";

    /** Everything under here needs the admin role. */
    public static final String ADMIN = V1 + "/admin";

    /** Founder-assisted onboarding (POST). */
    public static final String ADMIN_LAWYERS = ADMIN + "/lawyers";

    /** Spring's error page; must stay reachable so error responses can be rendered. */
    public static final String ERROR = "/error";
}

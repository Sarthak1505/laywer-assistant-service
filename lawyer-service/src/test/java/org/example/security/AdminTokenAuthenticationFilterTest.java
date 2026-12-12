package org.example.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Reading the token out of the Authorization header (no Spring context needed). */
class AdminTokenAuthenticationFilterTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Bearer abc123      | abc123",
            "bearer abc123      | abc123",    // the scheme is case-insensitive (RFC 7235)
            "BEARER abc123      | abc123",
            "  Bearer   abc123  | abc123",    // extra spaces around and between
    })
    void readsTheBearerToken(String header, String expected) {
        assertThat(AdminTokenAuthenticationFilter.bearerToken(header)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "abc123",               // token without a scheme
            "Bearer",               // scheme without a token
            "Bearer    ",
            "Basic YWRtaW46cHc=",   // another scheme
            "Bearerabc123"          // no space after the scheme
    })
    void ignoresAnythingElse(String header) {
        assertThat(AdminTokenAuthenticationFilter.bearerToken(header)).isNull();
    }
}

package org.example.util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Every check in ValidationUtil, with real values and the near misses that must fail. */
class ValidationUtilTest {

    // ---------- CNR ----------

    @ParameterizedTest
    @ValueSource(strings = {"HRGRA00004132026", "HRGRA10015552025", "HRGR010012342024"})
    void acceptsRealCnrs(String value) {
        assertThat(ValidationUtil.isValidCnr(value)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "HRGRA0000413202",     // 15 characters
            "HRGRA000041320261",   // 17 characters
            "hrgra00004132026",    // lower case
            "HRGRA00004132026 (Note the CNR number for future reference)"   // raw page text
    })
    void rejectsInvalidCnrs(String value) {
        assertThat(ValidationUtil.isValidCnr(value)).isFalse();
    }

    // ---------- bar number ----------

    @ParameterizedTest
    @ValueSource(strings = {"PH/2624/2024", "ph/2624/2024", " PH/2624/2024 ", "HR/1234/2015", "MAH/12345678/1982"})
    void acceptsBarNumbers(String value) {
        assertThat(ValidationUtil.isValidBarNumber(value)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PH-2624-2024", "PH/2624", "PH/2624/24", "/2624/2024", "PH/2624/2024/1", "PH/abc/2024"})
    void rejectsInvalidBarNumbers(String value) {
        assertThat(ValidationUtil.isValidBarNumber(value)).isFalse();
    }

    // ---------- WhatsApp number ----------

    @ParameterizedTest
    @ValueSource(strings = {"9800000000", "+919800000000", "919800000000"})
    void acceptsWhatsappNumbers(String value) {
        assertThat(ValidationUtil.isValidWhatsappNumber(value)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"98000", "98000-00000", "+91 9800000000", "phone"})
    void rejectsInvalidWhatsappNumbers(String value) {
        assertThat(ValidationUtil.isValidWhatsappNumber(value)).isFalse();
    }

    // ---------- court complex code ----------

    @ParameterizedTest
    @ValueSource(strings = {"1140024", "1140025", "1140026"})
    void acceptsCourtComplexCodes(String value) {
        assertThat(ValidationUtil.isValidCourtComplexCode(value)).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"114002", "11400250", "1140025@6,7@N", "Sohna"})
    void rejectsInvalidCourtComplexCodes(String value) {
        assertThat(ValidationUtil.isValidCourtComplexCode(value)).isFalse();
    }
}

package org.example.service.onboarding;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.example.constants.RegexPatterns;

import java.util.List;

/**
 * What the admin sends to onboard a lawyer. Validated before the service runs, so a typo
 * never costs a CAPTCHA.
 *
 * @param courtComplexCodes optional; empty = search every complex in app.coverage
 */
public record OnboardingRequest(
        @NotBlank
        String name,

        @NotBlank
        @Pattern(regexp = RegexPatterns.BAR_NUMBER,
                message = "must look like PH/2624/2024 (state code / number / year)")
        String barNumber,

        @NotBlank
        @Pattern(regexp = RegexPatterns.WHATSAPP_NUMBER, message = "must be 10 to 13 digits, optionally starting with +")
        String whatsappNumber,

        List<@Pattern(regexp = RegexPatterns.COURT_COMPLEX_CODE, message = "court complex codes are 7 digits, e.g. 1140025") String> courtComplexCodes
) {
}

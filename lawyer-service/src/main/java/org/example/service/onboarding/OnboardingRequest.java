package org.example.service.onboarding;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.example.constants.RegexPatterns;
import org.example.constants.ValidationMessages;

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
                message = ValidationMessages.BAR_NUMBER)
        String barNumber,

        @NotBlank
        @Pattern(regexp = RegexPatterns.WHATSAPP_NUMBER, message = ValidationMessages.WHATSAPP_NUMBER)
        String whatsappNumber,

        List<@Pattern(regexp = RegexPatterns.COURT_COMPLEX_CODE, message = ValidationMessages.COURT_COMPLEX_CODE) String> courtComplexCodes
) {
}

package org.example.service.onboarding;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What onboarding reports back: who was saved and which cases are now tracked. */
public record OnboardingResult(
        UUID lawyerId,
        String name,
        String barNumber,
        List<String> courtComplexCodes,
        int casesTracked,
        List<CaseSummary> cases
) {

    public record CaseSummary(String cnr, String title, LocalDate nextHearingDate, String courtName) {
    }
}

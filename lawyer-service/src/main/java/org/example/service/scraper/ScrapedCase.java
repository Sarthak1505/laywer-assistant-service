package org.example.service.scraper;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;
import java.util.List;

/**
 * One case as printed by the Python scraper (main.py). Field names match the JSON keys
 * exactly, so Jackson maps them without annotations; ISO dates ("2026-12-04") become LocalDate.
 * ignoreUnknown: a new field added to the scraper won't break Java before Java uses it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ScrapedCase(
        String cnr,
        String courtCode,
        // the court complex this case was found in, e.g. "1140025" (several can be searched at once)
        String courtComplexCode,
        String caseType,
        String caseNumber,
        String caseYear,
        List<String> petitioners,
        List<String> respondents,
        String advocate,
        String courtName,
        String courtNumber,
        String judgeName,
        LocalDate filingDate,
        LocalDate firstHearingDate,
        LocalDate previousHearingDate,
        LocalDate nextHearingDate,
        String caseStage,
        String caseStatus,
        Integer hearingCount,
        Integer orderCount,
        // false = only the list data was read (the caller asked to skip this case's detail page)
        boolean detailsFetched
) {
}

package org.example.service.onboarding;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.scraper.ScrapedCase;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Copies a scraped case onto the LegalCase entity that stores it. */
@Component
public class CaseMapper {

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public CaseMapper(ObjectMapper objectMapper) {
        // Our own copy with ISO dates ("2026-12-04", not [2026,12,4]), whatever the global Jackson
        // settings are: change detection compares these stored values with the next scrape.
        this.objectMapper = objectMapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /**
     * List fields (type, number, parties) are always copied. Detail fields (dates, court, stage,
     * counts) only when the scraper actually opened the detail page: a list-only record must never
     * overwrite a stored next hearing date with null.
     */
    public void mapScrapedCaseToLegalCase(ScrapedCase scraped, LegalCase legalCase, Instant now) {
        legalCase.setCnr(scraped.cnr());
        legalCase.setCourtCode(scraped.courtCode());
        if (scraped.courtComplexCode() != null) legalCase.setCourtComplexCode(scraped.courtComplexCode());
        legalCase.setCaseType(scraped.caseType());
        legalCase.setCaseNumber(scraped.caseNumber());
        legalCase.setCaseYear(scraped.caseYear());
        legalCase.setPetitioners(orEmpty(scraped.petitioners()));
        legalCase.setRespondents(orEmpty(scraped.respondents()));
        legalCase.setCaseTitle(title(scraped));

        if (scraped.detailsFetched()) {
            legalCase.setCourtName(scraped.courtName());
            legalCase.setCourtNumber(scraped.courtNumber());
            legalCase.setJudgeName(scraped.judgeName());
            legalCase.setFilingDate(scraped.filingDate());
            legalCase.setFirstHearingDate(scraped.firstHearingDate());
            legalCase.setPreviousHearingDate(scraped.previousHearingDate());
            legalCase.setNextHearingDate(scraped.nextHearingDate());
            legalCase.setCaseStage(scraped.caseStage());
            legalCase.setCaseStatus(status(scraped.caseStatus()));
            legalCase.setHearingCount(orZero(scraped.hearingCount()));
            legalCase.setOrderCount(orZero(scraped.orderCount()));
            // Kept for change detection: the next refresh compares against exactly what was seen
            legalCase.setLastScrapedData(objectMapper.convertValue(scraped, MAP));
            // "Checked" = its dates were read. A list-only record says nothing about dates, so it
            // must not count (LA-11: the one-hour re-check rule and the morning report rely on it).
            legalCase.setLastCheckedAt(now);
        }

        // NOT NULL columns. Needed because @Builder.Default values are not set by `new LegalCase()`.
        if (legalCase.getHearingCount() == null) legalCase.setHearingCount(0);
        if (legalCase.getOrderCount() == null) legalCase.setOrderCount(0);
        if (legalCase.getCaseStatus() == null) legalCase.setCaseStatus(CaseStatus.UNKNOWN);

        if (legalCase.getCreatedAt() == null) legalCase.setCreatedAt(now);
        legalCase.setUpdatedAt(now);
    }

    /** "GYAN PRAKASH KAUSHIK vs SNEHLATA KAUSHIK": how lawyers name a case. */
    static String title(ScrapedCase scraped) {
        String petitioner = first(scraped.petitioners());
        String respondent = first(scraped.respondents());
        if (petitioner == null && respondent == null) return null;
        if (respondent == null) return petitioner;
        if (petitioner == null) return respondent;
        return petitioner + " vs " + respondent;
    }

    public static CaseStatus status(String raw) {
        if (raw == null) return CaseStatus.UNKNOWN;
        try {
            return CaseStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return CaseStatus.UNKNOWN;   // a status we don't know yet: store it as unknown, don't crash
        }
    }

    private static String first(List<String> names) {
        return names == null || names.isEmpty() ? null : names.get(0);
    }

    private static List<String> orEmpty(List<String> list) {
        return list == null ? List.of() : List.copyOf(list);
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}

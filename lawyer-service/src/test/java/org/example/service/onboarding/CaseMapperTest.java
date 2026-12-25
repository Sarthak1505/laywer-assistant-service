package org.example.service.onboarding;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.scraper.ScrapedCase;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.time.LocalDate;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class CaseMapperTest {

    /** Spring builds its ObjectMapper the same way (ISO dates, java.time support). */
    private final ObjectMapper objectMapper = Jackson2ObjectMapperBuilder.json().build();
    private final CaseMapper mapper = new CaseMapper(objectMapper);
    private final Instant now = Instant.parse("2026-12-12T14:00:00Z");   // 19:30 IST

    /** A real case as printed by the scraper (main.py) on 28 Nov 2026. */
    static final String CASE_1_JSON = """
            {"cnr": "HRGRA00004132026", "courtComplexCode": "1140025", "courtCode": "HRGRA0", "caseType": "CS", "caseNumber": "321",
             "caseYear": "2026", "petitioners": ["GYAN PRAKASH KAUSHIK"], "respondents": ["SNEHLATA KAUSHIK"],
             "advocate": "Yashdeep Sharma", "courtName": "Civil Judge Senior Division, Taluka Court, Sohna",
             "courtNumber": "2", "judgeName": "Civil Judge (Junior Division)", "filingDate": "2026-07-17",
             "firstHearingDate": "2026-07-17", "previousHearingDate": "2026-11-27",
             "nextHearingDate": "2026-12-04", "caseStage": "Written Statement", "caseStatus": "PENDING",
             "hearingCount": 8, "orderCount": 7, "detailsFetched": true, "someFutureField": "ignored"}
            """;

    private ScrapedCase case1() throws Exception {
        return objectMapper.readValue(CASE_1_JSON, ScrapedCase.class);
    }

    @Test
    void readsTheScraperJsonAndIgnoresUnknownFields() throws Exception {
        ScrapedCase scraped = case1();
        assertThat(scraped.nextHearingDate()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(scraped.detailsFetched()).isTrue();
    }

    @Test
    void copiesEveryFieldOntoANewCase() throws Exception {
        LegalCase target = new LegalCase();
        mapper.mapScrapedCaseToLegalCase(case1(), target, now);

        assertThat(target.getCnr()).isEqualTo("HRGRA00004132026");
        assertThat(target.getCaseTitle()).isEqualTo("GYAN PRAKASH KAUSHIK vs SNEHLATA KAUSHIK");
        assertThat(target.getCaseYear()).isEqualTo("2026");
        assertThat(target.getCourtCode()).isEqualTo("HRGRA0");
        assertThat(target.getCourtComplexCode()).isEqualTo("1140025");   // the evening refresh searches by it
        assertThat(target.getCourtNumber()).isEqualTo("2");
        assertThat(target.getNextHearingDate()).isEqualTo(LocalDate.of(2026, 12, 4));
        assertThat(target.getPreviousHearingDate()).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(target.getCaseStatus()).isEqualTo(CaseStatus.PENDING);
        assertThat(target.getHearingCount()).isEqualTo(8);
        assertThat(target.getOrderCount()).isEqualTo(7);
        assertThat(target.getCreatedAt()).isEqualTo(now);
        assertThat(target.getLastCheckedAt()).isEqualTo(now);
        // stored exactly as seen, with ISO dates, for the next refresh to compare against
        assertThat(target.getLastScrapedData())
                .containsEntry("nextHearingDate", "2026-12-04")
                .containsEntry("cnr", "HRGRA00004132026");
    }

    @Test
    void listOnlyRecordNeverWipesStoredDetails() throws Exception {
        LegalCase stored = new LegalCase();
        mapper.mapScrapedCaseToLegalCase(case1(), stored, now);

        ScrapedCase listOnly = new ScrapedCase("HRGRA00004132026", "HRGRA0", "1140025", "CS", "321", "2026",
                java.util.List.of("GYAN PRAKASH KAUSHIK"), java.util.List.of("SNEHLATA KAUSHIK"), "Yashdeep Sharma",
                null, null, null, null, null, null, null, null, null, null, null, false);
        mapper.mapScrapedCaseToLegalCase(listOnly, stored, now.plus(Duration.ofDays(1)));

        assertThat(stored.getNextHearingDate()).isEqualTo(LocalDate.of(2026, 12, 4));   // kept
        assertThat(stored.getHearingCount()).isEqualTo(8);
        assertThat(stored.getLastCheckedAt()).isEqualTo(now);   // dates weren't read, so not "checked"
        assertThat(stored.getUpdatedAt()).isEqualTo(now.plus(Duration.ofDays(1)));
        assertThat(stored.getCreatedAt()).isEqualTo(now);                                // not reset
    }

    @Test
    void unknownOrMissingStatusBecomesUnknown() {
        assertThat(CaseMapper.status("pending")).isEqualTo(CaseStatus.PENDING);
        assertThat(CaseMapper.status("CLOSED")).isEqualTo(CaseStatus.UNKNOWN);
        assertThat(CaseMapper.status(null)).isEqualTo(CaseStatus.UNKNOWN);
    }
}

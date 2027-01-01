package org.example.web;

import org.example.AbstractIntegrationTest;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /v1/admin/lawyers end to end: HTTP → security → validation → OnboardingService → JPA →
 * PostgreSQL (schema from Flyway V1). Only eCourts is replaced: the ScraperClient returns
 * fixed cases, because the real one needs a human for the CAPTCHA.
 */
class AdminLawyerOnboardingIT extends AbstractIntegrationTest {

    private static final String SOHNA = "1140025";
    private static final String YASHDEEP = """
            {"name": "Yashdeep Sharma", "barNumber": "PH/2624/2024", "whatsappNumber": "9800000000"}
            """;
    private static final String ROHIT = """
            {"name": "Rohit Verma", "barNumber": "PH/1111/2019", "whatsappNumber": "9700000000"}
            """;

    @MockBean
    ScraperClient scraper;   // unstubbed complexes return an empty list (Mockito's default for List)

    private static ScrapedCase scraped(String cnr, String nextHearingDate) {
        return new ScrapedCase(cnr, cnr.substring(0, 6), SOHNA, "CS", "321", "2026",
                List.of("GYAN PRAKASH KAUSHIK"), List.of("SNEHLATA KAUSHIK"), "Yashdeep Sharma",
                "Civil Judge Senior Division, Taluka Court, Sohna", "2", "Civil Judge (Junior Division)",
                LocalDate.of(2026, 7, 17), LocalDate.of(2026, 7, 17), LocalDate.of(2026, 11, 27),
                LocalDate.parse(nextHearingDate), "Written Statement", "PENDING", 8, 7, true);
    }

    private void sohnaReturns(String barNumber, ScrapedCase... cases) {
        // one scraper call per onboarding, for all the Gurugram complexes; the cases say they're from Sohna
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), eq(barNumber))).thenReturn(List.of(cases));
    }

    private ResultActions onboard(String body) throws Exception {
        return mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer " + ADMIN_TOKEN)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void onboardingStoresTheLawyerTheCasesAndTheLinks() throws Exception {
        sohnaReturns("PH/2624/2024", scraped("HRGRA00004132026", "2026-12-04"), scraped("HRGRA10015552025", "2026-12-23"));

        onboard(YASHDEEP)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.casesTracked").value(2))
                .andExpect(jsonPath("$.courtComplexCodes[0]").value(SOHNA));

        assertThat(count("lawyers")).isEqualTo(1);
        assertThat(count("legal_cases")).isEqualTo(2);
        assertThat(count("lawyer_cases")).isEqualTo(2);

        // Postgres types round-trip: text[] array, DATE, jsonb with ISO dates, the dirty-checked total
        Map<String, Object> lawyer = jdbc.queryForMap(
                "SELECT array_to_string(court_complex_codes, ',') AS codes, total_cases_tracked FROM lawyers");
        assertThat(lawyer).containsEntry("codes", SOHNA).containsEntry("total_cases_tracked", 2);
        // every court searched counts as a search, so discovery knows when each was last looked at (LA-12)
        assertThat(count("lawyer_complex_searches")).isEqualTo(3);
        // LA-16: the welcome message is queued with the lawyer
        assertThat(jdbc.queryForObject("SELECT template FROM notifications", String.class)).isEqualTo("WELCOME_LAWYER");
        assertThat(jdbc.queryForObject("SELECT body FROM notifications", String.class)).contains("We are now tracking your 2 cases");

        Map<String, Object> legalCase = jdbc.queryForMap("""
                SELECT next_hearing_date, case_status, array_to_string(petitioners, ',') AS petitioners,
                       last_scraped_data->>'nextHearingDate' AS stored_next_date
                FROM legal_cases WHERE cnr = 'HRGRA00004132026'""");
        assertThat(legalCase.get("next_hearing_date").toString()).isEqualTo("2026-12-04");
        assertThat(legalCase).containsEntry("case_status", "PENDING")
                .containsEntry("petitioners", "GYAN PRAKASH KAUSHIK")
                .containsEntry("stored_next_date", "2026-12-04");
    }

    @Test
    void secondOnboardingOfTheSameBarNumberIs409AndChangesNothing() throws Exception {
        sohnaReturns("PH/2624/2024", scraped("HRGRA00004132026", "2026-12-04"));
        onboard(YASHDEEP).andExpect(status().isCreated());

        onboard(YASHDEEP).andExpect(status().isConflict());

        assertThat(count("lawyers")).isEqualTo(1);
        assertThat(count("lawyer_cases")).isEqualTo(1);
    }

    @Test
    void aCaseSharedByTwoLawyersIsStoredOnceWithTwoLinks() throws Exception {
        sohnaReturns("PH/2624/2024", scraped("HRGRA00004132026", "2026-12-04"));
        sohnaReturns("PH/1111/2019", scraped("HRGRA00004132026", "2026-12-04"));

        onboard(YASHDEEP).andExpect(status().isCreated());
        onboard(ROHIT).andExpect(status().isCreated());

        assertThat(count("legal_cases")).isEqualTo(1);
        assertThat(count("lawyer_cases")).isEqualTo(2);
    }

    @Test
    void aFailedScrapeReturns503AndSavesNothing() throws Exception {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString()))
                .thenThrow(new ScrapeFailedException(Reason.BLOCKED, "blocked by eCourts"));

        onboard(YASHDEEP)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reason").value("BLOCKED"));

        assertThat(count("lawyers")).isZero();
        assertThat(count("legal_cases")).isZero();
        assertThat(count("lawyer_cases")).isZero();
        assertThat(count("notifications")).isZero();
    }

    @Test
    void withoutATokenNothingRunsAndNothingIsSaved() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").contentType(MediaType.APPLICATION_JSON).content(YASHDEEP))
                .andExpect(status().isUnauthorized());

        verify(scraper, never()).scrapeByBarNumber(anyString(), anyString(), anyList(), anyString());
        assertThat(count("lawyers")).isZero();
    }

    @Test
    void anInvalidBodyIs400AndNeverStartsTheScraper() throws Exception {
        onboard("""
                {"name": "Yashdeep Sharma", "barNumber": "PH-2624", "whatsappNumber": "9800000000"}
                """).andExpect(status().isBadRequest());

        verify(scraper, never()).scrapeByBarNumber(anyString(), anyString(), anyList(), anyString());
    }

    @Test
    void theOldUnversionedPathIsDeniedEvenWithAToken() throws Exception {
        mvc.perform(post("/admin/lawyers").header("Authorization", "Bearer " + ADMIN_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON).content(YASHDEEP))
                .andExpect(status().isForbidden());
        verify(scraper, never()).scrapeByBarNumber(anyString(), anyString(), anyList(), anyString());
    }

    @Test
    void pathsWithoutARuleAreDenied() throws Exception {
        mvc.perform(get("/v1/admin/lawyers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator")).andExpect(status().isUnauthorized());
    }
}

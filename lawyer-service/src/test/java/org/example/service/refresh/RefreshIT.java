package org.example.service.refresh;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.example.AbstractIntegrationTest;
import org.example.FixedClockConfig;
import org.example.ScrapedCases;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.hamcrest.Matcher;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RefreshService end to end on a real PostgreSQL (every Flyway migration): plan →
 * scraper → change detection → case_history, links, searches. Only eCourts is replaced.
 * "Today" is 24 Dec 2026 (FixedClockConfig).
 */
@Import(FixedClockConfig.class)
class RefreshIT extends AbstractIntegrationTest {

    private static final String SOHNA = "1140025";
    private static final String DISTRICT_COURT = "1140024";

    // Yashdeep's cases, as onboarding stored them
    private static final String DUE = "HRGRA00005482025";          // hearing 23 Dec, Sohna → due
    private static final String NOT_DUE = "HRGRA00004132026";      // hearing 15 Jan, Sohna → skip
    private static final String OTHER_COMPLEX = "HRGR020025732025"; // hearing 18 Jan, District Court → not searched
    private static final String NEW_CASE = "HRGRA10099992026";

    @MockBean
    ScraperClient scraper;
    @Autowired
    RefreshService refreshService;
    @Autowired
    ObjectMapper objectMapper;

    private UUID yashdeep;

    @BeforeEach
    void storedData() {
        yashdeep = UUID.randomUUID();
        jdbc.update("INSERT INTO lawyers (id, name, bar_number, state_code, district, whatsapp_number, court_complex_codes, total_cases_tracked) "
                + "VALUES (?, 'Yashdeep Sharma', 'PH/2624/2024', 'Haryana', 'Gurugram', '9800000000', ARRAY['1140024','1140025'], 3)", yashdeep);
        link(storedCase(DUE, "2026-12-23", SOHNA));
        link(storedCase(NOT_DUE, "2027-01-15", SOHNA));
        link(storedCase(OTHER_COMPLEX, "2027-01-18", DISTRICT_COURT));
    }

    /** Stored defaults match ScrapedCases defaults: stage Consideration, 5 hearings, 5 orders, same court and judge. */
    private UUID storedCase(String cnr, String next, String complex) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO legal_cases (id, cnr, case_title, case_status, next_hearing_date, previous_hearing_date, court_complex_code, "
                        + "case_stage, court_name, court_number, judge_name, hearing_count, order_count) "
                        + "VALUES (?, ?, 'A vs B', 'PENDING', CAST(? AS DATE), DATE '2026-12-01', ?, 'Consideration', ?, ?, ?, 5, 5)",
                id, cnr, next, complex, ScrapedCases.COURT, ScrapedCases.COURT_NUMBER, ScrapedCases.JUDGE);
        return id;
    }

    private void link(UUID caseId) {
        jdbc.update("INSERT INTO lawyer_cases (lawyer_id, case_id, tracked) VALUES (?, ?, true)", yashdeep, caseId);
    }

    private void scraperReturns(ScrapedCase... cases) {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenReturn(List.of(cases));
    }

    /** The refresh the night run does, with its result as JSON (what GET /v1/admin/jobs summarises). */
    private Result refresh() throws Exception {
        return new Result(objectMapper.writeValueAsString(refreshService.refresh(yashdeep)));
    }

    /** Assertions on the result by JSON path, e.g. has("$.changes", hasSize(3)). */
    private record Result(String json) {
        @SuppressWarnings({"unchecked", "rawtypes"})
        Result has(String path, Object expected) {
            Matcher matcher = expected instanceof Matcher<?> m ? m : equalTo(expected);
            MatcherAssert.assertThat(path, JsonPath.read(json, path), matcher);
            return this;
        }
    }

    private LocalDate nextHearing(String cnr) {
        return jdbc.queryForObject("SELECT next_hearing_date FROM legal_cases WHERE cnr = ?", LocalDate.class, cnr);
    }

    @Test
    void aNewDateIsRecordedInHistoryAndTheCaseIsUpdated() throws Exception {
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                ScrapedCases.listOnly(NOT_DUE, SOHNA));

        refresh()
                .has("$.searched", true)
                .has("$.changes", hasSize(3))
                .has("$.changes[0].field", "NEXT_HEARING_DATE")
                .has("$.changes[0].oldValue", "2026-12-23")
                .has("$.changes[0].newValue", "2027-01-20")
                .has("$.waiting", empty())
                .has("$.missingCases", empty());

        // only Sohna searched, the not-due Sohna case listed but not opened
        verify(scraper).scrapeByBarNumber("Haryana", "Gurugram", List.of(SOHNA), "PH/2624/2024", Set.of(NOT_DUE));
        assertThat(nextHearing(DUE)).isEqualTo(LocalDate.of(2027, 1, 20));
        assertThat(jdbc.queryForList("SELECT field_changed FROM case_history ORDER BY field_changed", String.class))
                .containsExactly("CASE_STAGE", "NEXT_HEARING_DATE", "ORDER_COUNT");
        assertThat(nextHearing(NOT_DUE)).isEqualTo(LocalDate.of(2027, 1, 15));   // list-only: dates untouched
    }

    @Test
    void nothingDueMeansNoBrowser() throws Exception {
        jdbc.update("UPDATE legal_cases SET next_hearing_date = DATE '2027-01-10' WHERE cnr = ?", DUE);

        refresh().has("$.searched", false);

        verify(scraper, never()).scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet());
    }

    @Test
    void anUnchangedDateKeepsTheCaseDueAndIsStaleAfterThreeDays() throws Exception {
        UUID olderCase = storedCase("HRGRA00007772025", "2026-12-20", SOHNA);
        link(olderCase);
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-01", "2026-12-23", "Consideration", 5, 5),
                ScrapedCases.detail("HRGRA00007772025", SOHNA, "2026-12-01", "2026-12-20", "Consideration", 5, 5),
                ScrapedCases.listOnly(NOT_DUE, SOHNA));

        refresh()
                .has("$.changes", empty())
                .has("$.waiting[*].cnr", contains("HRGRA00007772025", DUE))
                .has("$.waiting[0].daysSinceHearing", 4)
                .has("$.waiting[0].stale", true)
                .has("$.waiting[1].daysSinceHearing", 1)
                .has("$.waiting[1].stale", false);

        assertThat(count("case_history")).isZero();
        assertThat(nextHearing(DUE)).isEqualTo(LocalDate.of(2026, 12, 23));   // still due tomorrow
    }

    @Test
    void aNewCaseIsAddedAndLinked() throws Exception {
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                ScrapedCases.listOnly(NOT_DUE, SOHNA),
                ScrapedCases.detail(NEW_CASE, SOHNA, null, "2027-02-01", "Appearance", 1, 0));

        refresh()
                .has("$.newCases[*].cnr", contains(NEW_CASE));

        Map<String, Object> link = jdbc.queryForMap("SELECT lc.tracked, c.next_hearing_date FROM lawyer_cases lc "
                + "JOIN legal_cases c ON c.id = lc.case_id WHERE c.cnr = ? AND lc.lawyer_id = ?", NEW_CASE, yashdeep);
        assertThat(link.get("tracked")).isEqualTo(true);
        assertThat(jdbc.queryForObject("SELECT total_cases_tracked FROM lawyers WHERE id = ?", Integer.class, yashdeep)).isEqualTo(4);
    }

    @Test
    void aNewCaseInAnotherCourtDoesNotChangeTheLawyersCourts() throws Exception {   // their choice (LA-12)
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                ScrapedCases.listOnly(NOT_DUE, SOHNA),
                ScrapedCases.detail("HRGRA20011112026", "1140026", null, "2027-02-01", "Appearance", 1, 0),
                ScrapedCases.detail("HRGRA20022222026", "1140026", null, "2027-02-02", "Appearance", 1, 0));

        refresh();

        assertThat(jdbc.queryForObject("SELECT array_to_string(court_complex_codes, ',') FROM lawyers WHERE id = ?", String.class, yashdeep))
                .isEqualTo("1140024,1140025");
        assertThat(jdbc.queryForObject("SELECT total_cases_tracked FROM lawyers WHERE id = ?", Integer.class, yashdeep)).isEqualTo(5);
    }

    @Test
    void anEditMadeDuringTheScrapeIsNotOverwritten() throws Exception {
        // While the scraper runs (minutes), someone pauses the lawyer and the total changes.
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenAnswer(call -> {
            jdbc.update("UPDATE lawyers SET is_active = false, total_cases_tracked = 10 WHERE id = ?", yashdeep);
            return List.of(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                    ScrapedCases.listOnly(NOT_DUE, SOHNA),
                    ScrapedCases.detail(NEW_CASE, SOHNA, null, "2027-02-01", "Appearance", 1, 0));
        });

        refresh();

        Map<String, Object> lawyer = jdbc.queryForMap("SELECT is_active, total_cases_tracked FROM lawyers WHERE id = ?", yashdeep);
        assertThat(lawyer.get("is_active")).isEqualTo(false);          // the pause survives
        assertThat(lawyer.get("total_cases_tracked")).isEqualTo(11);   // 10 + 1 new, not 3 + 1
    }

    @Test
    void aTrackedCaseMissingFromTheResultsIsMarked() throws Exception {
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6));   // NOT_DUE absent

        refresh()
                .has("$.missingCases[*].cnr", contains(NOT_DUE));

        assertThat(jdbc.queryForObject("SELECT lc.missing_since IS NOT NULL FROM lawyer_cases lc JOIN legal_cases c "
                + "ON c.id = lc.case_id WHERE c.cnr = ?", Boolean.class, NOT_DUE)).isTrue();
        // the District Court case wasn't searched, so it can't be missing
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lawyer_cases WHERE missing_since IS NOT NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void missingCasesAreListedInCnrOrder() throws Exception {   // the same response every time, whatever the map order
        link(storedCase("HRGRA09999062026", "2027-02-01", SOHNA));
        link(storedCase("HRGRA09999012026", "2027-02-01", SOHNA));
        link(storedCase("HRGRA09999042026", "2027-02-01", SOHNA));
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6));

        refresh()
                .has("$.missingCases[*].cnr", contains(
                        NOT_DUE, "HRGRA09999012026", "HRGRA09999042026", "HRGRA09999062026"));
    }

    @Test
    void aCaseSeenAgainIsNoLongerMissing() throws Exception {
        jdbc.update("UPDATE lawyer_cases SET missing_since = now() WHERE case_id = (SELECT id FROM legal_cases WHERE cnr = ?)", NOT_DUE);
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                ScrapedCases.listOnly(NOT_DUE, SOHNA));

        refresh().has("$.missingCases", empty());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM lawyer_cases WHERE missing_since IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    void anEmptyResultMarksNothingMissing() throws Exception {   // every case ending at once is unlikely: a human checks first
        scraperReturns();

        refresh()
                .has("$.missingCases", empty())
                .has("$.warnings", hasSize(1))
                .has("$.waiting[*].cnr", contains(DUE));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM lawyer_cases WHERE missing_since IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    void implausibleDataIsRejectedAndNothingChanges() throws Exception {
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 3, 6),   // hearings 5 → 3
                ScrapedCases.listOnly(NOT_DUE, SOHNA));

        refresh()
                .has("$.rejected[0].cnr", DUE)
                .has("$.changes", empty())
                .has("$.waiting[*].cnr", contains(DUE));   // still due: checked again tomorrow

        assertThat(count("case_history")).isZero();
        assertThat(nextHearing(DUE)).isEqualTo(LocalDate.of(2026, 12, 23));
    }

    @Test
    void aFailedScrapeSavesNothing() throws Exception {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet()))
                .thenThrow(new ScrapeFailedException(Reason.BLOCKED, "blocked by eCourts"));

        assertThatThrownBy(this::refresh).isInstanceOf(ScrapeFailedException.class)
                .satisfies(e -> assertThat(((ScrapeFailedException) e).reason()).isEqualTo(Reason.BLOCKED));

        assertThat(count("case_history")).isZero();
        assertThat(count("lawyer_complex_searches")).isZero();
        assertThat(nextHearing(DUE)).isEqualTo(LocalDate.of(2026, 12, 23));
    }

    @Test
    void theSearchIsRecordedPerComplex() throws Exception {
        scraperReturns(ScrapedCases.detail(DUE, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6),
                ScrapedCases.listOnly(NOT_DUE, SOHNA));

        refresh();

        assertThat(jdbc.queryForList("SELECT court_complex_code FROM lawyer_complex_searches WHERE lawyer_id = ?", String.class, yashdeep))
                .containsExactly(SOHNA);
        assertThat(jdbc.queryForObject("SELECT last_refreshed_at IS NOT NULL FROM lawyers WHERE id = ?", Boolean.class, yashdeep)).isTrue();
    }

    @Test
    void anUnknownLawyerFailsBeforeAnyScrape() {
        assertThatThrownBy(() -> refreshService.refresh(UUID.randomUUID())).isInstanceOf(LawyerNotFoundException.class);
        verify(scraper, never()).scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), any());
    }

    @Test
    void theDirectRefreshEndpointIsGone() throws Exception {   // LA-12: every refresh goes through the job queue
        mvc.perform(post("/v1/admin/lawyers/" + yashdeep + "/refresh").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().is4xxClientError());
    }
}

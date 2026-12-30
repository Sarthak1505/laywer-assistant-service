package org.example.service.jobs;

import org.example.AbstractIntegrationTest;
import org.example.FixedClockConfig;
import org.example.ScrapedCases;
import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.RunType;
import org.example.service.refresh.RefreshService;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The job queue end to end (LA-11): runs starting, the worker refreshing lawyers one by one,
 * retries by failure reason, expiry, and the morning report. Real Postgres; only eCourts is faked.
 * The app's clock says 24 Dec 2026, noon IST (FixedClockConfig); run times are passed explicitly.
 */
@Import(FixedClockConfig.class)
class JobsIT extends AbstractIntegrationTest {

    private static final LocalDate TODAY = FixedClockConfig.TODAY;
    private static final Instant NOON = TODAY.atTime(12, 0).atZone(TimeConstants.INDIA).toInstant();
    private static final String SOHNA = "1140025";

    @MockBean
    ScraperClient scraper;
    @Autowired
    JobWorker worker;
    @Autowired
    JobQueue queue;
    @Autowired
    UncheckedReportService reportService;
    @Autowired
    RefreshService refreshService;

    /** Bar numbers in the order the scraper was called. */
    private final List<String> scraped = new ArrayList<>();

    private static Instant ist(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(TimeConstants.INDIA).toInstant();
    }

    private UUID lawyer(String name, String barNumber) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO lawyers (id, name, bar_number, state_code, district, whatsapp_number, court_complex_codes) "
                + "VALUES (?, ?, ?, 'Haryana', 'Gurugram', '9800000000', ARRAY['1140025'])", id, name, barNumber);
        return id;
    }

    private UUID storedCase(String cnr, String nextHearing) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO legal_cases (id, cnr, case_title, case_status, next_hearing_date, previous_hearing_date, "
                        + "court_complex_code, case_stage, court_name, court_number, judge_name, hearing_count, order_count) "
                        + "VALUES (?, ?, 'A vs B', 'PENDING', CAST(? AS DATE), DATE '2026-12-01', ?, 'Consideration', ?, ?, ?, 5, 5)",
                id, cnr, nextHearing, SOHNA, ScrapedCases.COURT, ScrapedCases.COURT_NUMBER, ScrapedCases.JUDGE);
        return id;
    }

    private void link(UUID lawyerId, UUID caseId) {
        jdbc.update("INSERT INTO lawyer_cases (lawyer_id, case_id, tracked) VALUES (?, ?, true)", lawyerId, caseId);
    }

    /** eCourts answers every search with these cases, and records who was searched. */
    private void eCourtsShows(ScrapedCase... cases) {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenAnswer(call -> {
            scraped.add(call.getArgument(3));
            return List.of(cases);
        });
    }

    /** eCourts shows each lawyer (by bar number) their own cases. */
    private void eCourtsShowsPerLawyer(Map<String, List<ScrapedCase>> casesByBarNumber) {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenAnswer(call -> {
            String barNumber = call.getArgument(3);
            scraped.add(barNumber);
            return casesByBarNumber.getOrDefault(barNumber, List.of());
        });
    }

    private void eCourtsFails(Reason reason) {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenAnswer(call -> {
            scraped.add(call.getArgument(3));
            throw new ScrapeFailedException(reason, "test: " + reason);
        });
    }

    private Map<String, Object> job(UUID lawyerId) {
        return jdbc.queryForMap("SELECT * FROM scrape_jobs WHERE lawyer_id = ? ORDER BY created_at DESC LIMIT 1", lawyerId);
    }

    // ---- runs and the queue -------------------------------------------------------------------

    @Test
    void theNightRunStartsOnceWhenItsWindowOpens() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-24"));   // hearing today: due tonight
        UUID other = lawyer("Other Advocate", "PH/1/2020");
        link(other, storedCase("HRGRA00004132026", "2027-01-15"));      // nothing due

        worker.prepare(ist(TODAY, 21, 59));
        assertThat(count("scrape_jobs")).isZero();

        worker.prepare(ist(TODAY, 22, 0));
        worker.prepare(ist(TODAY, 22, 1));   // the next tick: the run has already started

        assertThat(count("scrape_jobs")).isEqualTo(1);
        assertThat(job(yashdeep)).containsEntry("status", "PENDING").containsEntry("run_type", "NIGHT");
        assertThat(((java.sql.Timestamp) job(yashdeep).get("deadline")).toInstant()).isEqualTo(ist(TODAY.plusDays(1), 0, 0));
    }

    @Test
    void theMorningRunOnlyQueuesHearingsBeforeToday() {
        UUID yesterday = lawyer("Hearing Yesterday", "PH/1/2020");
        link(yesterday, storedCase("HRGRA00005482025", "2026-12-23"));
        UUID today = lawyer("Hearing Today", "PH/2/2020");
        link(today, storedCase("HRGRA00004132026", "2026-12-24"));   // hasn't happened yet at 8 AM

        worker.prepare(ist(TODAY, 8, 0));

        assertThat(jdbc.queryForList("SELECT lawyer_id FROM scrape_jobs", UUID.class)).containsExactly(yesterday);
    }

    @Test
    void aLawyerHasAtMostOneOpenJob() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));

        assertThat(worker.enqueueNow(RunType.NIGHT).added()).isEqualTo(1);
        assertThat(worker.enqueueNow(RunType.NIGHT).added()).isZero();
        assertThat(count("scrape_jobs")).isEqualTo(1);
    }

    @Test
    void theWorkerRefreshesTheMostOverdueLawyerFirstAndKeepsASummary() {
        UUID recent = lawyer("Recent Advocate", "PH/1/2020");
        link(recent, storedCase("HRGRA00005482025", "2026-12-23"));
        UUID overdue = lawyer("Overdue Advocate", "PH/2/2020");
        link(overdue, storedCase("HRGRA00004132026", "2026-12-20"));
        worker.enqueueNow(RunType.NIGHT);
        eCourtsShowsPerLawyer(Map.of(
                "PH/1/2020", List.of(ScrapedCases.detail("HRGRA00005482025", SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6)),
                "PH/2/2020", List.of(ScrapedCases.detail("HRGRA00004132026", SOHNA, "2026-12-20", "2027-01-10", "Consideration", 5, 5))));

        worker.processReadyJobs();

        assertThat(scraped).containsExactly("PH/2/2020", "PH/1/2020");   // most overdue first, one at a time
        assertThat(job(recent)).containsEntry("status", "DONE").containsEntry("attempts", 1);
        assertThat(jdbc.queryForObject("SELECT result->>'changes' FROM scrape_jobs WHERE lawyer_id = ?", String.class, recent))
                .isEqualTo("3");   // date, stage, order count
    }

    @Test
    void aSharedCaseIsReadOnceEvenWhenECourtsHasNoNewDateYet() {
        UUID shared = storedCase("HRGRA00005482025", "2026-12-23");
        UUID first = lawyer("First Advocate", "PH/1/2020");
        UUID second = lawyer("Second Advocate", "PH/2/2020");
        link(first, shared);
        link(second, shared);
        worker.enqueueNow(RunType.NIGHT);
        // eCourts still shows the old date: the case stays due, but it was read just now
        eCourtsShows(ScrapedCases.detail("HRGRA00005482025", SOHNA, "2026-12-01", "2026-12-23", "Consideration", 5, 5));

        worker.processReadyJobs();

        assertThat(scraped).hasSize(1);   // the other lawyer's job found nothing to open: no browser, no CAPTCHA
        assertThat(job(first)).containsEntry("status", "DONE");
        assertThat(job(second)).containsEntry("status", "DONE");
        assertThat(jdbc.queryForList("SELECT result->>'searched' FROM scrape_jobs ORDER BY started_at", String.class))
                .containsExactlyInAnyOrder("true", "false");
    }

    // ---- failures -----------------------------------------------------------------------------

    @Test
    void eCourtsDownIsRetriedFiveMinutesLater() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));
        worker.enqueueNow(RunType.NIGHT);
        eCourtsFails(Reason.SITE_UNAVAILABLE);

        worker.processReadyJobs();
        worker.processReadyJobs();   // same moment: not ready again yet

        assertThat(scraped).hasSize(1);
        Map<String, Object> job = job(yashdeep);
        assertThat(job).containsEntry("status", "PENDING").containsEntry("attempts", 1)
                .containsEntry("last_reason", "SITE_UNAVAILABLE");
        assertThat(((java.sql.Timestamp) job.get("next_attempt_at")).toInstant()).isEqualTo(NOON.plusSeconds(300));
    }

    @Test
    void blockedPausesEveryPendingJobForFourHours() {
        UUID first = lawyer("First Advocate", "PH/1/2020");
        link(first, storedCase("HRGRA00005482025", "2026-12-20"));
        UUID second = lawyer("Second Advocate", "PH/2/2020");
        link(second, storedCase("HRGRA00004132026", "2026-12-23"));
        worker.enqueueNow(RunType.NIGHT);
        eCourtsFails(Reason.BLOCKED);

        worker.processReadyJobs();

        assertThat(scraped).containsExactly("PH/1/2020");   // the second lawyer wasn't tried
        assertThat(jdbc.queryForList("SELECT next_attempt_at FROM scrape_jobs", java.sql.Timestamp.class))
                .allSatisfy(at -> assertThat(at.toInstant()).isAfterOrEqualTo(NOON.plusSeconds(4 * 3600)));
    }

    @Test
    void aPageLayoutChangeFailsAtOnce() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));
        worker.enqueueNow(RunType.NIGHT);
        eCourtsFails(Reason.LAYOUT_CHANGED);

        worker.processReadyJobs();

        assertThat(job(yashdeep)).containsEntry("status", "FAILED").containsEntry("last_reason", "LAYOUT_CHANGED");
    }

    @Test
    void jobsStillPendingWhenTheWindowClosesExpire() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));
        worker.enqueueNow(RunType.NIGHT);   // window: until 14:00

        worker.prepare(ist(TODAY, 14, 0));

        assertThat(job(yashdeep)).containsEntry("status", "EXPIRED");
        assertThat(worker.enqueueNow(RunType.NIGHT).added()).isEqualTo(1);   // no longer open: can be queued again
    }

    @Test
    void jobsInterruptedByACrashGoBackToPending() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));
        worker.enqueueNow(RunType.NIGHT);
        jdbc.update("UPDATE scrape_jobs SET status = 'RUNNING'");

        assertThat(queue.resetInterrupted()).isEqualTo(1);
        assertThat(job(yashdeep)).containsEntry("status", "PENDING");
    }

    // ---- the morning report -------------------------------------------------------------------

    @Test
    void theMorningReportSaysWhyEachDateIsMissing() throws Exception {
        // eCourts was down for this lawyer's last job
        UUID down = lawyer("Down Advocate", "PH/1/2020");
        link(down, storedCase("HRGRA00000000001", "2026-12-23"));
        // our side: the job never ran (no job at all)
        UUID ours = lawyer("Ours Advocate", "PH/2/2020");
        link(ours, storedCase("HRGRA00000000002", "2026-12-23"));
        // read after the hearing, eCourts still shows it 3 days later
        UUID stale = lawyer("Stale Advocate", "PH/3/2020");
        UUID staleCase = storedCase("HRGRA00000000003", "2026-12-21");
        link(stale, staleCase);
        jdbc.update("UPDATE legal_cases SET last_checked_at = ? WHERE id = ?",
                java.sql.Timestamp.from(ist(LocalDate.of(2026, 12, 23), 22, 0)), staleCase);
        // read yesterday after the hearing: normal, nothing to say yet
        UUID fine = lawyer("Fine Advocate", "PH/4/2020");
        UUID fineCase = storedCase("HRGRA00000000004", "2026-12-23");
        link(fine, fineCase);
        jdbc.update("UPDATE legal_cases SET last_checked_at = ? WHERE id = ?",
                java.sql.Timestamp.from(ist(LocalDate.of(2026, 12, 23), 22, 0)), fineCase);
        // a hearing today is not part of this morning's report
        link(fine, storedCase("HRGRA00000000005", "2026-12-24"));

        queue.enqueue(RunType.MORNING, TODAY, NOON.plusSeconds(3600), List.of(
                new org.example.domain.repository.LawyerDueSummary(down, "Down Advocate", 1, LocalDate.of(2026, 12, 23))), NOON);
        eCourtsFails(Reason.SITE_UNAVAILABLE);
        worker.processReadyJobs();   // fails; its retry is after the window

        assertThat(reportService.build(TODAY, NOON)).isEqualTo(3);
        assertThat(reportService.build(TODAY, NOON)).isZero();   // building twice adds nothing

        mvc.perform(get("/v1/admin/unchecked").param("date", "2026-12-24").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lawyers", hasSize(3)))
                .andExpect(jsonPath("$.lawyers[0].lawyerName").value("Down Advocate"))
                .andExpect(jsonPath("$.lawyers[0].ecourtsUnavailable[0].cnr").value("HRGRA00000000001"))
                .andExpect(jsonPath("$.lawyers[1].lawyerName").value("Ours Advocate"))
                .andExpect(jsonPath("$.lawyers[1].notFetched[0].hearingDate").value("2026-12-23"))
                .andExpect(jsonPath("$.lawyers[2].lawyerName").value("Stale Advocate"))
                .andExpect(jsonPath("$.lawyers[2].notPublished[0].cnr").value("HRGRA00000000003"));

        // the next morning, "not published" for the same hearing is not sent again
        reportService.build(TODAY.plusDays(1), NOON);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM unchecked_cases WHERE reason = 'NOT_PUBLISHED'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void theReportIsBuiltOnceWhenTheMorningWindowCloses() {
        UUID ours = lawyer("Ours Advocate", "PH/2/2020");
        link(ours, storedCase("HRGRA00000000002", "2026-12-23"));

        worker.prepare(ist(TODAY, 8, 0));    // the morning run starts
        worker.prepare(ist(TODAY, 9, 29));
        assertThat(count("unchecked_cases")).isZero();

        worker.prepare(ist(TODAY, 9, 30));   // window closed: the job expires, the report is built
        worker.prepare(ist(TODAY, 9, 31));

        assertThat(job(ours)).containsEntry("status", "EXPIRED");
        assertThat(jdbc.queryForObject("SELECT reason FROM unchecked_cases", String.class)).isEqualTo("NOT_FETCHED");
        assertThat(jdbc.queryForObject("SELECT reported_at IS NOT NULL FROM scrape_runs WHERE run_type = 'MORNING'", Boolean.class))
                .isTrue();
    }

    @Test
    void theMorningMessagesAreQueuedWhenTheWindowCloses() {   // LA-15
        UUID lawyer = lawyer("Ours Advocate", "PH/2/2020");
        link(lawyer, storedCase("HRGRA00005482025", "2026-12-23"));

        worker.prepare(ist(TODAY, 8, 0));    // the morning run starts; its job never runs
        worker.prepare(ist(TODAY, 9, 30));   // window closed: report built, its message queued
        worker.prepare(ist(TODAY, 9, 31));   // nothing more

        assertThat(jdbc.queryForList("SELECT template FROM notifications WHERE lawyer_id = ?", String.class, lawyer))
                .containsExactly("UNCHECKED_NOT_FETCHED");
        assertThat(jdbc.queryForObject("SELECT sent_at IS NOT NULL FROM unchecked_cases", Boolean.class)).isTrue();
    }

    @Test
    void aCaseFetchedAfterTheReportIsNoLongerReported() throws Exception {   // e.g. the operator retried at 09:35
        UUID ours = lawyer("Ours Advocate", "PH/2/2020");
        link(ours, storedCase("HRGRA00005482025", "2026-12-23"));
        assertThat(reportService.build(TODAY, NOON)).isEqualTo(1);   // NOT_FETCHED: never read since the hearing

        eCourtsShows(ScrapedCases.detail("HRGRA00005482025", SOHNA, "2026-12-23", "2027-01-13", "Arguments", 6, 6));
        refreshService.refresh(ours);

        assertThat(jdbc.queryForObject("SELECT resolved_at IS NOT NULL FROM unchecked_cases", Boolean.class)).isTrue();  // kept, marked
        mvc.perform(get("/v1/admin/unchecked").param("date", "2026-12-24").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lawyers", hasSize(0)));   // nothing left to tell the lawyer
    }

    @Test
    void aFreshReadResolvesOnlyRowsItMakesUntrue() {
        UUID lawyer = lawyer("Ours Advocate", "PH/2/2020");
        UUID notFetched = storedCase("HRGRA00000000001", "2026-12-23");        // never read since the hearing
        UUID notPublished = storedCase("HRGRA00000000002", "2026-12-21");      // read, still the old date on day 3
        UUID alreadySent = storedCase("HRGRA00000000003", "2026-12-23");
        link(lawyer, notFetched);
        link(lawyer, notPublished);
        link(lawyer, alreadySent);
        jdbc.update("UPDATE legal_cases SET last_checked_at = ? WHERE id = ?",
                java.sql.Timestamp.from(ist(LocalDate.of(2026, 12, 23), 22, 0)), notPublished);
        assertThat(reportService.build(TODAY, NOON)).isEqualTo(3);
        jdbc.update("UPDATE unchecked_cases SET sent_at = ? WHERE case_id = ?", java.sql.Timestamp.from(NOON), alreadySent);

        // eCourts still shows the old dates for the first two; the sent one has a new date
        eCourtsShows(ScrapedCases.detail("HRGRA00000000001", SOHNA, "2026-12-01", "2026-12-23", "Consideration", 5, 5),
                ScrapedCases.detail("HRGRA00000000002", SOHNA, "2026-12-01", "2026-12-21", "Consideration", 5, 5),
                ScrapedCases.detail("HRGRA00000000003", SOHNA, "2026-12-23", "2027-01-13", "Arguments", 6, 6));
        refreshService.refresh(lawyer);

        assertThat(resolved(notFetched)).isTrue();      // "we couldn't fetch it": we just did
        assertThat(resolved(notPublished)).isFalse();   // "eCourts hasn't published it": still true
        assertThat(resolved(alreadySent)).isFalse();    // what the lawyer was told is never changed
    }

    private boolean resolved(UUID caseId) {
        return jdbc.queryForObject("SELECT resolved_at IS NOT NULL FROM unchecked_cases WHERE case_id = ?", Boolean.class, caseId);
    }

    // ---- the Sunday discovery (LA-12) ---------------------------------------------------------

    @Test
    void theSundayRunQueuesEveryActiveLawyerWithoutBlockingTheirDateRefresh() {
        LocalDate sunday = LocalDate.of(2026, 12, 27);
        UUID active = lawyer("Active Advocate", "PH/1/2020");
        UUID paused = lawyer("Paused Advocate", "PH/2/2020");
        jdbc.update("UPDATE lawyers SET is_active = false WHERE id = ?", paused);

        worker.prepare(ist(sunday, 11, 0));
        worker.prepare(ist(sunday, 11, 1));   // the next tick adds nothing

        assertThat(jdbc.queryForList("SELECT lawyer_id FROM scrape_jobs WHERE run_type = 'DISCOVERY'", UUID.class))
                .containsExactly(active);
        assertThat(job(active)).containsEntry("deadline", java.sql.Timestamp.from(ist(sunday, 14, 0)));
        // the same lawyer can still get tonight's date refresh while discovery is open
        assertThat(queue.enqueue(RunType.NIGHT, sunday, ist(sunday.plusDays(1), 0, 0), List.of(
                new org.example.domain.repository.LawyerDueSummary(active, "Active Advocate", 1, sunday)), ist(sunday, 11, 2)))
                .isEqualTo(1);
    }

    @Test
    void aDiscoveryJobSearchesEveryCourtAndOpensOnlyNewCases() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024");
        jdbc.update("UPDATE lawyers SET court_complex_codes = ARRAY['1140024','1140025'] WHERE id = ?", lawyer);
        link(lawyer, storedCase("HRGRA00004132026", "2027-01-15"));   // known, nothing due
        worker.enqueueNow(RunType.DISCOVERY);
        eCourtsShows(ScrapedCases.listOnly("HRGRA00004132026", SOHNA),
                ScrapedCases.detail("HRGR020099992026", "1140024", null, "2027-02-01", "Appearance", 1, 0));

        worker.processReadyJobs();

        verify(scraper).scrapeByBarNumber("Haryana", "Gurugram", List.of("1140024", SOHNA), "PH/2624/2024",
                java.util.Set.of("HRGRA00004132026"));
        assertThat(job(lawyer)).containsEntry("status", "DONE");
        assertThat(jdbc.queryForObject("SELECT result->>'newCases' FROM scrape_jobs WHERE lawyer_id = ?", String.class, lawyer))
                .isEqualTo("1");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lawyer_cases lc JOIN legal_cases c ON c.id = lc.case_id "
                + "WHERE lc.lawyer_id = ? AND c.cnr = 'HRGR020099992026' AND lc.tracked", Integer.class, lawyer)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT court_complex_code FROM lawyer_complex_searches WHERE lawyer_id = ? "
                + "ORDER BY court_complex_code", String.class, lawyer)).containsExactly("1140024", SOHNA);
    }

    @Test
    void aFailedDiscoveryDoesNotChangeTheMorningReportsReason() throws Exception {
        UUID lawyer = lawyer("Ours Advocate", "PH/2/2020");
        link(lawyer, storedCase("HRGRA00000000002", "2026-12-23"));
        queue.enqueueDiscovery(TODAY, NOON.plusSeconds(3600), List.of(lawyer), null, NOON);
        eCourtsFails(Reason.SITE_UNAVAILABLE);
        worker.processReadyJobs();   // discovery failed with eCourts down; no date refresh ran

        reportService.build(TODAY, NOON);

        // the date refresh never ran: that's on our side, not "eCourts was unavailable"
        assertThat(jdbc.queryForObject("SELECT reason FROM unchecked_cases", String.class)).isEqualTo("NOT_FETCHED");
    }

    // ---- the admin API ------------------------------------------------------------------------

    @Test
    void enqueueAndListThroughTheApi() throws Exception {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024");
        link(yashdeep, storedCase("HRGRA00005482025", "2026-12-23"));

        mvc.perform(post("/v1/admin/jobs/enqueue").param("run", "NIGHT").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lawyersDue").value(1))
                .andExpect(jsonPath("$.added").value(1));

        mvc.perform(get("/v1/admin/jobs").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].lawyerName").value("Yashdeep Sharma"))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
    }
}

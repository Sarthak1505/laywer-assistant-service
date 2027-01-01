package org.example.service.notifications;

import org.example.AbstractIntegrationTest;
import org.example.FixedClockConfig;
import org.example.ScrapedCases;
import org.example.constants.TimeConstants;
import org.example.domain.entity.Notification;
import org.example.domain.repository.LegalCaseRepository;
import org.example.service.jobs.UncheckedReportService;
import org.example.service.refresh.RefreshService;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The notifications queue end to end (LA-15): a refresh or the morning report queues messages,
 * the dispatcher sends them. Real Postgres; eCourts and the sender are faked.
 * The app's clock says 24 Dec 2026, noon IST (FixedClockConfig).
 */
@Import(FixedClockConfig.class)
class NotificationsIT extends AbstractIntegrationTest {

    private static final LocalDate TODAY = FixedClockConfig.TODAY;
    private static final Instant NOON = TODAY.atTime(12, 0).atZone(TimeConstants.INDIA).toInstant();
    private static final String SOHNA = "1140025";
    private static final String CNR = "HRGRA00005482025";

    @MockBean
    ScraperClient scraper;
    @MockBean
    NotificationSender sender;
    @Autowired
    RefreshService refreshService;
    @Autowired
    NotificationService notificationService;
    @Autowired
    NotificationDispatcher dispatcher;
    @Autowired
    UncheckedReportService reportService;
    @Autowired
    LegalCaseRepository legalCaseRepository;

    private UUID lawyer(String name, String barNumber, String phone) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO lawyers (id, name, bar_number, state_code, district, whatsapp_number, court_complex_codes) "
                + "VALUES (?, ?, ?, 'Haryana', 'Gurugram', ?, ARRAY['1140025'])", id, name, barNumber, phone);
        return id;
    }

    private UUID storedCase(String cnr, String nextHearing) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO legal_cases (id, cnr, case_title, case_type, case_number, case_year, case_status, "
                        + "next_hearing_date, previous_hearing_date, court_complex_code, case_stage, court_name, court_number, "
                        + "judge_name, hearing_count, order_count) "
                        + "VALUES (?, ?, 'A vs B', 'CS', '1', '2026', 'PENDING', CAST(? AS DATE), DATE '2026-12-01', ?, "
                        + "'Consideration', ?, ?, ?, 5, 5)",
                id, cnr, nextHearing, SOHNA, ScrapedCases.COURT, ScrapedCases.COURT_NUMBER, ScrapedCases.JUDGE);
        return id;
    }

    private void link(UUID lawyerId, UUID caseId, boolean tracked) {
        jdbc.update("INSERT INTO lawyer_cases (lawyer_id, case_id, tracked) VALUES (?, ?, ?)", lawyerId, caseId, tracked);
    }

    private void eCourtsShows(ScrapedCase... cases) {
        when(scraper.scrapeByBarNumber(anyString(), anyString(), anyList(), anyString(), anySet())).thenReturn(List.of(cases));
    }

    private List<String> bodiesFor(UUID lawyerId) {
        return jdbc.queryForList("SELECT body FROM notifications WHERE lawyer_id = ? ORDER BY created_at, template", String.class, lawyerId);
    }

    // ---- next date changed --------------------------------------------------------------------

    @Test
    void aNewNextDateIsQueuedForEveryLawyerTrackingTheCaseThenSent() {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID partner = lawyer("Partner Advocate", "PH/1/2020", "9800002222");   // same case, other side
        UUID stopped = lawyer("Stopped Tracking", "PH/2/2020", "9800003333");
        UUID shared = storedCase(CNR, "2026-12-24");
        link(yashdeep, shared, true);
        link(partner, shared, true);
        link(stopped, shared, false);
        eCourtsShows(ScrapedCases.detail(CNR, SOHNA, "2026-12-24", "2027-01-13", "Arguments", 6, 6));

        refreshService.refresh(yashdeep);   // only Yashdeep's search ran

        String expected = """
                *Next date updated*

                Case: CS/1/2026 A vs B

                Court: Civil Judge, Sohna

                Next date: 13 Jan 2027

                We will message you when the court gives a new date.""";
        assertThat(bodiesFor(yashdeep)).containsExactly(expected);
        assertThat(bodiesFor(partner)).containsExactly(expected);
        assertThat(bodiesFor(stopped)).isEmpty();
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM notifications", String.class)).containsExactly("PENDING");

        assertThat(dispatcher.sendDue(NOON)).isEqualTo(2);
        verify(sender).send(eq("9800001111"), any(Notification.class));
        verify(sender).send(eq("9800002222"), any(Notification.class));
        assertThat(jdbc.queryForList("SELECT DISTINCT status FROM notifications", String.class)).containsExactly("SENT");
        assertThat(dispatcher.sendDue(NOON.plusSeconds(30))).isZero();   // never sent twice
    }

    @Test
    void otherChangesAndUnchangedDatesSendNothing() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        link(lawyer, storedCase(CNR, "2026-12-24"), true);
        // eCourts still shows today's date (not updated yet), but the stage changed
        eCourtsShows(ScrapedCases.detail(CNR, SOHNA, "2026-12-01", "2026-12-24", "Arguments", 5, 5));

        refreshService.refresh(lawyer);

        assertThat(count("case_history")).isEqualTo(1);
        assertThat(count("notifications")).isZero();
    }

    @Test
    void theSameMessageIsQueuedOnlyOnceADay() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID caseId = storedCase(CNR, "2027-01-13");
        link(lawyer, caseId, true);
        var legalCase = legalCaseRepository.findById(caseId).orElseThrow();

        assertThat(notificationService.nextDateChanged(legalCase, NOON)).isEqualTo(1);
        assertThat(notificationService.nextDateChanged(legalCase, NOON.plusSeconds(3600))).isZero();       // same day
        assertThat(notificationService.nextDateChanged(legalCase, NOON.plusSeconds(24 * 3600))).isEqualTo(1);   // next day
    }

    // ---- the 9:30 "couldn't check" messages ---------------------------------------------------

    @Test
    void theMorningReportIsOneMessagePerLawyerPerReason() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID notFetched1 = storedCase("HRGRA00000000001", "2026-12-23");
        UUID notFetched2 = storedCase("HRGRA00000000002", "2026-12-22");
        UUID notPublished = storedCase("HRGRA00000000003", "2026-12-21");
        link(lawyer, notFetched1, true);
        link(lawyer, notFetched2, true);
        link(lawyer, notPublished, true);
        jdbc.update("UPDATE legal_cases SET last_checked_at = ? WHERE id = ?",
                java.sql.Timestamp.from(LocalDate.of(2026, 12, 23).atTime(22, 0).atZone(TimeConstants.INDIA).toInstant()),
                notPublished);
        reportService.build(TODAY, NOON);

        assertThat(notificationService.uncheckedReport(TODAY, NOON)).isEqualTo(2);
        assertThat(notificationService.uncheckedReport(TODAY, NOON)).isZero();   // rows are marked sent

        assertThat(bodiesFor(lawyer)).containsExactlyInAnyOrder(
                "*Next date not published yet*\n\neCourts has not published the next date for:\n\n"
                        + "CS/1/2026 A vs B (hearing 21 Dec)\n\nWe will keep checking and message you when it appears.",
                "*Could not get the next date*\n\nWe could not fetch the latest next date for:\n\n"
                        + "CS/1/2026 A vs B (hearing 22 Dec); CS/1/2026 A vs B (hearing 23 Dec)\n\n"
                        + "Please check on eCourts. We are looking into it.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM unchecked_cases WHERE sent_at IS NULL", Integer.class)).isZero();
    }

    @Test
    void resolvedRowsAreNotSent() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        link(lawyer, storedCase(CNR, "2026-12-23"), true);
        reportService.build(TODAY, NOON);   // NOT_FETCHED
        eCourtsShows(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2027-01-13", "Arguments", 6, 6));
        refreshService.refresh(lawyer);    // the operator retried before 09:30: we have the date now

        assertThat(notificationService.uncheckedReport(TODAY, NOON)).isZero();
        assertThat(bodiesFor(lawyer)).singleElement().asString().startsWith("*Next date updated*");
    }

    // ---- sending ------------------------------------------------------------------------------

    @Test
    void aFailedSendIsRetriedThenGivenUpAfterThreeAttempts() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID caseId = storedCase(CNR, "2027-01-13");
        link(lawyer, caseId, true);
        notificationService.nextDateChanged(legalCaseRepository.findById(caseId).orElseThrow(), NOON);
        doThrow(new IllegalStateException("provider down")).when(sender).send(anyString(), any());

        assertThat(dispatcher.sendDue(NOON)).isZero();
        assertThat(dispatcher.sendDue(NOON.plusSeconds(60))).isZero();   // not due again until 5 minutes later
        dispatcher.sendDue(NOON.plusSeconds(300));
        dispatcher.sendDue(NOON.plusSeconds(600));

        var row = jdbc.queryForMap("SELECT status, attempts, last_error FROM notifications");
        assertThat(row).containsEntry("status", "FAILED").containsEntry("attempts", 3);
        assertThat((String) row.get("last_error")).contains("provider down");
        dispatcher.sendDue(NOON.plusSeconds(3600));
        assertThat(jdbc.queryForObject("SELECT attempts FROM notifications", Integer.class)).isEqualTo(3);
    }

    @Test
    void aRequestMetaRejectsFailsAtOnceAndKeepsMetasIdWhenSent() {   // LA-16
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID caseId = storedCase(CNR, "2027-01-13");
        link(lawyer, caseId, true);
        notificationService.nextDateChanged(legalCaseRepository.findById(caseId).orElseThrow(), NOON);
        doThrow(new NotificationSendException("WhatsApp answered HTTP 400: template does not exist", false))
                .when(sender).send(anyString(), any());

        dispatcher.sendDue(NOON);

        assertThat(jdbc.queryForMap("SELECT status, attempts FROM notifications"))
                .containsEntry("status", "FAILED").containsEntry("attempts", 1);   // no retries: same answer every time

        jdbc.update("UPDATE notifications SET status = 'PENDING'");
        org.mockito.Mockito.reset(sender);
        when(sender.send(anyString(), any())).thenReturn("wamid.TEST123");
        dispatcher.sendDue(NOON);
        assertThat(jdbc.queryForObject("SELECT provider_message_id FROM notifications", String.class)).isEqualTo("wamid.TEST123");
    }

    @Test
    void aPausedLawyerIsNotMessaged() {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID caseId = storedCase(CNR, "2027-01-13");
        link(lawyer, caseId, true);
        notificationService.nextDateChanged(legalCaseRepository.findById(caseId).orElseThrow(), NOON);
        jdbc.update("UPDATE lawyers SET is_active = false WHERE id = ?", lawyer);

        dispatcher.sendDue(NOON);

        verify(sender, never()).send(anyString(), any());
        assertThat(jdbc.queryForObject("SELECT status FROM notifications", String.class)).isEqualTo("FAILED");
    }

    // ---- the admin API ------------------------------------------------------------------------

    @Test
    void theOperatorSeesTheDaysMessages() throws Exception {
        UUID lawyer = lawyer("Yashdeep Sharma", "PH/2624/2024", "9800001111");
        UUID caseId = storedCase(CNR, "2027-01-13");
        link(lawyer, caseId, true);
        notificationService.nextDateChanged(legalCaseRepository.findById(caseId).orElseThrow(), NOON);

        mvc.perform(get("/v1/admin/notifications").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].template").value("next_date_changed"))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].lawyerId").value(lawyer.toString()));
        mvc.perform(get("/v1/admin/notifications").param("date", "2026-12-23").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/v1/admin/notifications"))
                .andExpect(status().isUnauthorized());
    }
}

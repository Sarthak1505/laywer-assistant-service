package org.example.service.refresh;

import org.example.constants.RefreshConstants;
import org.example.constants.TimeConstants;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The due rule and the plan, with "today" fixed: no database, no clock. */
class RefreshPlannerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);
    private static final Instant NOW = TODAY.atTime(22, 30).atZone(TimeConstants.INDIA).toInstant();
    private static final String DISTRICT_COURT = "1140024";
    private static final String SOHNA = "1140025";

    private static final Lawyer YASHDEEP = Lawyer.builder().id(UUID.randomUUID()).name("Yashdeep Sharma")
            .barNumber("PH/2624/2024").courtComplexCodes(List.of(DISTRICT_COURT, SOHNA)).build();

    private static LegalCase legalCase(String cnr, String nextHearingDate, CaseStatus status, String complex) {
        return LegalCase.builder().cnr(cnr).caseTitle("A vs B").caseStatus(status).courtComplexCode(complex)
                .nextHearingDate(nextHearingDate == null ? null : LocalDate.parse(nextHearingDate)).build();
    }

    private static LegalCase pending(String cnr, String nextHearingDate, String complex) {
        return legalCase(cnr, nextHearingDate, CaseStatus.PENDING, complex);
    }

    // ---- the due rule -------------------------------------------------------------------------

    @Test
    void aHearingYesterdayIsDue() {
        assertThat(RefreshPlanner.isDue(pending("HRGRA00000000001", "2026-12-23", SOHNA), TODAY)).isTrue();
    }

    @Test
    void aHearingTodayIsDue() {   // the boundary: on or before today
        assertThat(RefreshPlanner.isDue(pending("HRGRA00000000002", "2026-12-24", SOHNA), TODAY)).isTrue();
    }

    @Test
    void aHearingTomorrowIsNotDue() {
        assertThat(RefreshPlanner.isDue(pending("HRGRA00000000003", "2026-12-25", SOHNA), TODAY)).isFalse();
    }

    @Test
    void anOldHearingStaysDueUntilANewDateIsSeen() {   // eCourts not updated for days: keep checking
        assertThat(RefreshPlanner.isDue(pending("HRGRA00000000004", "2026-12-01", SOHNA), TODAY)).isTrue();
    }

    @Test
    void closedCasesAreNeverDue() {
        assertThat(RefreshPlanner.isDue(legalCase("HRGRA00000000005", "2026-12-20", CaseStatus.DISPOSED, SOHNA), TODAY)).isFalse();
        assertThat(RefreshPlanner.isDue(legalCase("HRGRA00000000006", "2026-12-20", CaseStatus.TRANSFERRED, SOHNA), TODAY)).isFalse();
    }

    @Test
    void anUnknownStatusIsStillChecked() {   // when unsure, keep checking
        assertThat(RefreshPlanner.isDue(legalCase("HRGRA00000000007", "2026-12-20", CaseStatus.UNKNOWN, SOHNA), TODAY)).isTrue();
        assertThat(RefreshPlanner.isDue(legalCase("HRGRA00000000008", "2026-12-20", null, SOHNA), TODAY)).isTrue();
    }

    @Test
    void aCaseWithoutANextDateIsNotDueDaily() {   // weekly discovery sees it; daily would cost a CAPTCHA each evening
        assertThat(RefreshPlanner.isDue(pending("HRGRA00000000009", null, SOHNA), TODAY)).isFalse();
    }

    // ---- the plan -----------------------------------------------------------------------------

    /** Tonight's plan: due by today, nothing untracked, nothing read in the last hour. */
    private static RefreshPlan plan(List<LegalCase> tracked, LocalDate today) {
        return RefreshPlanner.plan(YASHDEEP, tracked, List.of(), today, today, NOW.minus(RefreshConstants.RECHECK_AFTER));
    }

    @Test
    void searchesOnlyComplexesWithDueCasesAndSkipsTheRestThere() {
        List<LegalCase> tracked = List.of(
                pending("HRGRA00005482025", "2026-12-23", SOHNA),            // due
                pending("HRGRA10015552025", "2026-12-23", SOHNA),            // due
                pending("HRGRA00004132026", "2027-01-15", SOHNA),            // not due, same complex → skip
                pending("HRGR020025732025", "2027-01-18", DISTRICT_COURT));  // not due, other complex → not searched

        RefreshPlan plan = plan(tracked, TODAY);

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr)
                .containsExactly("HRGRA00005482025", "HRGRA10015552025");
        assertThat(plan.complexesToSearch()).containsExactly(SOHNA);   // District Court: no CAPTCHA tonight
        assertThat(plan.skipDetails()).containsExactly("HRGRA00004132026");
        assertThat(plan.oldestDueDate()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(plan.hasDueCases()).isTrue();
    }

    @Test
    void dueCasesInTwoComplexesSearchBoth() {
        RefreshPlan plan = plan(List.of(
                pending("HRGRA00005482025", "2026-12-20", SOHNA),
                pending("HRGR020025732025", "2026-12-24", DISTRICT_COURT)), TODAY);

        assertThat(plan.complexesToSearch()).containsExactly(DISTRICT_COURT, SOHNA);
        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr)
                .containsExactly("HRGRA00005482025", "HRGR020025732025");   // most overdue first
        assertThat(plan.oldestDueDate()).isEqualTo(LocalDate.of(2026, 12, 20));
    }

    @Test
    void noDueCasesMeansNothingToSearch() {
        RefreshPlan plan = plan(List.of(pending("HRGRA00004132026", "2027-01-15", SOHNA)), TODAY);

        assertThat(plan.hasDueCases()).isFalse();
        assertThat(plan.complexesToSearch()).isEmpty();
        assertThat(plan.skipDetails()).isEmpty();
        assertThat(plan.oldestDueDate()).isNull();
    }

    @Test
    void aDueCaseWithAnUnknownComplexSearchesAllTheLawyersComplexes() {
        RefreshPlan plan = plan(List.of(
                pending("HRGRA00005482025", "2026-12-23", null),
                pending("HRGRA00004132026", "2027-01-15", null)), TODAY);

        assertThat(plan.complexesToSearch()).containsExactly(DISTRICT_COURT, SOHNA);   // rather than miss it
        assertThat(plan.skipDetails()).containsExactly("HRGRA00004132026");
    }

    @Test
    void aClosedCaseIsNeitherDueNorOpened() {
        RefreshPlan plan = plan(List.of(
                pending("HRGRA00005482025", "2026-12-23", SOHNA),
                legalCase("HRGRA00000000005", "2026-12-20", CaseStatus.DISPOSED, SOHNA)), TODAY);

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr).containsExactly("HRGRA00005482025");
        assertThat(plan.skipDetails()).containsExactly("HRGRA00000000005");
    }

    // ---- LA-11: untracked cases, the one-hour re-check, the morning cut-off --------------------

    @Test
    void anUntrackedCaseIsListedButNeverOpened() {
        RefreshPlan plan = RefreshPlanner.plan(YASHDEEP, List.of(pending("HRGRA00005482025", "2026-12-23", SOHNA)),
                List.of(pending("HRGRA00000000099", "2026-12-20", SOHNA)),   // untracked, even though its date passed
                TODAY, TODAY, NOW.minus(RefreshConstants.RECHECK_AFTER));

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr).containsExactly("HRGRA00005482025");
        assertThat(plan.skipDetails()).containsExactly("HRGRA00000000099");
    }

    @Test
    void aSharedCaseReadInTheLastHourIsNotOpenedAgain() {
        LegalCase readByAnotherLawyersJob = pending("HRGRA00005482025", "2026-12-23", SOHNA);
        readByAnotherLawyersJob.setLastCheckedAt(NOW.minus(Duration.ofMinutes(10)));
        LegalCase readYesterday = pending("HRGRA10015552025", "2026-12-23", SOHNA);
        readYesterday.setLastCheckedAt(NOW.minus(Duration.ofDays(1)));

        RefreshPlan plan = plan(List.of(readByAnotherLawyersJob, readYesterday), TODAY);

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr).containsExactly("HRGRA10015552025");
        assertThat(plan.skipDetails()).containsExactly("HRGRA00005482025");
    }

    @Test
    void ifEveryDueCaseWasJustReadThereIsNothingToSearch() {   // no browser, no CAPTCHA for this lawyer
        LegalCase justRead = pending("HRGRA00005482025", "2026-12-23", SOHNA);
        justRead.setLastCheckedAt(NOW.minus(Duration.ofMinutes(5)));

        assertThat(plan(List.of(justRead), TODAY).hasDueCases()).isFalse();
    }

    @Test
    void theMorningRunLeavesTodaysHearingsAlone() {   // they haven't happened yet
        List<LegalCase> tracked = List.of(pending("HRGRA00005482025", "2026-12-23", SOHNA),
                pending("HRGRA10015552025", "2026-12-24", SOHNA));

        RefreshPlan plan = RefreshPlanner.plan(YASHDEEP, tracked, List.of(), TODAY, TODAY.minusDays(1),
                NOW.minus(RefreshConstants.RECHECK_AFTER));

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr).containsExactly("HRGRA00005482025");
    }

    // ---- the Sunday discovery (LA-12) ---------------------------------------------------------

    private static RefreshPlan discovery(List<LegalCase> tracked, List<String> courts) {
        return RefreshPlanner.discoveryPlan(YASHDEEP, tracked, List.of(), TODAY, courts, NOW.minus(RefreshConstants.RECHECK_AFTER));
    }

    @Test
    void discoverySearchesAllTheLawyersCourtsEvenWithNothingDue() {
        LegalCase notDue = pending("HRGRA00004132026", "2027-01-15", SOHNA);
        LegalCase otherCourt = pending("HRGR020025732025", "2027-01-18", DISTRICT_COURT);

        RefreshPlan plan = discovery(List.of(notDue, otherCourt), null);

        assertThat(plan.complexesToSearch()).containsExactly(DISTRICT_COURT, SOHNA);
        assertThat(plan.dueCases()).isEmpty();
        // every known case is only listed: the pages opened are the new cases
        assertThat(plan.skipDetails()).containsExactlyInAnyOrder("HRGRA00004132026", "HRGR020025732025");
    }

    @Test
    void aCaseDueInASearchedCourtIsOpenedToo() {   // its page costs no extra CAPTCHA
        LegalCase due = pending("HRGRA00005482025", "2026-12-23", SOHNA);

        RefreshPlan plan = discovery(List.of(due), null);

        assertThat(plan.dueCases()).extracting(RefreshPlan.DueCase::cnr).containsExactly("HRGRA00005482025");
        assertThat(plan.skipDetails()).isEmpty();
    }

    @Test
    void discoveryOfOneAddedCourtSearchesOnlyThatCourt() {
        LegalCase dueElsewhere = pending("HRGRA00005482025", "2026-12-23", SOHNA);

        RefreshPlan plan = discovery(List.of(dueElsewhere), List.of("1140026"));

        assertThat(plan.complexesToSearch()).containsExactly("1140026");
        assertThat(plan.dueCases()).isEmpty();   // the night run handles Sohna
    }

    @Test
    void aLawyerWithNoCourtsHasNothingToSearch() {
        Lawyer noCourts = Lawyer.builder().id(UUID.randomUUID()).name("New").barNumber("PH/1/2020").build();
        RefreshPlan plan = RefreshPlanner.discoveryPlan(noCourts, List.of(), List.of(), TODAY, null, NOW);
        assertThat(plan.complexesToSearch()).isEmpty();   // no browser
    }
}

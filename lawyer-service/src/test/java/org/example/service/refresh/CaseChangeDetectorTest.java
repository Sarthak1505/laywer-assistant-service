package org.example.service.refresh;

import org.example.ScrapedCases;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseField;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.scraper.ScrapedCase;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CaseChangeDetectorTest {

    private static final String CNR = "HRGRA00005482025";
    private static final String SOHNA = "1140025";

    /** Stored as onboarding saved it: next hearing 23 Dec, stage Consideration, 5 hearings / 5 orders. */
    private static LegalCase stored() {
        return LegalCase.builder().cnr(CNR).nextHearingDate(LocalDate.of(2026, 12, 23)).caseStage("Consideration")
                .caseStatus(CaseStatus.PENDING).courtName(ScrapedCases.COURT).courtNumber(ScrapedCases.COURT_NUMBER)
                .judgeName(ScrapedCases.JUDGE).hearingCount(5).orderCount(5).build();
    }

    @Test
    void nothingChangedMeansNoChanges() {
        ScrapedCase same = ScrapedCases.detail(CNR, SOHNA, "2026-12-01", "2026-12-23", "Consideration", 5, 5);
        assertThat(CaseChangeDetector.detect(stored(), same)).isEmpty();
    }

    @Test
    void aNewDateANewStageAndANewOrderAreThreeChanges() {
        ScrapedCase afterHearing = ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6);

        assertThat(CaseChangeDetector.detect(stored(), afterHearing)).containsExactly(
                new FieldChange(CaseField.NEXT_HEARING_DATE, "2026-12-23", "2027-01-20"),
                new FieldChange(CaseField.CASE_STAGE, "Consideration", "Arguments"),
                new FieldChange(CaseField.ORDER_COUNT, "5", "6"));
    }

    @Test
    void aListOnlyRecordIsNeverAChange() {   // "not read" must never look like "removed"
        assertThat(CaseChangeDetector.detect(stored(), ScrapedCases.listOnly(CNR, SOHNA))).isEmpty();
    }

    @Test
    void movingToAnotherCourtroomIsACourtChange() {
        ScrapedCase scraped = ScrapedCases.detail(CNR, SOHNA, "2026-12-01", "2026-12-23", "Consideration", 5, 5);
        LegalCase stored = stored();
        stored.setCourtNumber("5");

        List<FieldChange> changes = CaseChangeDetector.detect(stored, scraped);

        assertThat(changes).extracting(FieldChange::field).containsExactly(CaseField.COURT);
        assertThat(changes.get(0).oldValue()).endsWith("(court no. 5)");
        assertThat(changes.get(0).newValue()).endsWith("(court no. 2)");
    }

    @Test
    void aDisposedCaseIsAStatusChange() {
        ScrapedCase disposed = new ScrapedCase(CNR, "HRGRA0", SOHNA, "CS", "1", "2026", List.of("A"), List.of("B"), null,
                ScrapedCases.COURT, ScrapedCases.COURT_NUMBER, ScrapedCases.JUDGE, null, null,
                LocalDate.of(2026, 12, 23), null, "Consideration", "DISPOSED", 6, 5, true);

        assertThat(CaseChangeDetector.detect(stored(), disposed)).contains(
                new FieldChange(CaseField.CASE_STATUS, "PENDING", "DISPOSED"),
                new FieldChange(CaseField.NEXT_HEARING_DATE, "2026-12-23", null));
    }

    @Test
    void aFirstValueForAnEmptyFieldIsAChange() {
        LegalCase stored = stored();
        stored.setCaseStage(null);
        ScrapedCase scraped = ScrapedCases.detail(CNR, SOHNA, "2026-12-01", "2026-12-23", "Evidence", 5, 5);

        assertThat(CaseChangeDetector.detect(stored, scraped))
                .containsExactly(new FieldChange(CaseField.CASE_STAGE, null, "Evidence"));
    }

    @Test
    void extraSpacesAreNotAChange() {
        ScrapedCase scraped = ScrapedCases.detail(CNR, SOHNA, "2026-12-01", "2026-12-23", "  Consideration ", 5, 5);
        assertThat(CaseChangeDetector.detect(stored(), scraped)).isEmpty();
    }
}

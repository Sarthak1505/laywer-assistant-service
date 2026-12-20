package org.example.service.refresh;

import org.example.ScrapedCases;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.scraper.ScrapedCase;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CaseSanityCheckTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);
    private static final String CNR = "HRGRA00005482025";
    private static final String SOHNA = "1140025";

    private static LegalCase stored() {
        return LegalCase.builder().cnr(CNR).nextHearingDate(LocalDate.of(2026, 12, 23))
                .caseStatus(CaseStatus.PENDING).hearingCount(5).orderCount(5).build();
    }

    private static List<String> problems(ScrapedCase scraped) {
        return CaseSanityCheck.problems(stored(), scraped, TODAY);
    }

    @Test
    void aNormalUpdateIsFine() {
        assertThat(problems(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 6, 6))).isEmpty();
    }

    @Test
    void nextHearingBeforeThePreviousOneIsRejected() {
        assertThat(problems(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2026-11-01", "Arguments", 6, 6)))
                .singleElement().asString().contains("before the previous hearing");
    }

    @Test
    void aDateYearsAwayIsRejected() {   // e.g. 2062 misread for 2026
        assertThat(problems(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2062-01-20", "Arguments", 6, 6)))
                .singleElement().asString().contains("more than 2 years away");
    }

    @Test
    void countsThatGoDownAreRejected() {   // history and orders only grow on eCourts
        assertThat(problems(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", "2027-01-20", "Arguments", 3, 2))).hasSize(2);
    }

    @Test
    void aPendingCaseLosingItsDateIsRejected() {
        assertThat(problems(ScrapedCases.detail(CNR, SOHNA, "2026-12-23", null, "Arguments", 6, 6)))
                .singleElement().asString().contains("lost its next hearing date");
    }

    @Test
    void aDisposedCaseWithoutANextDateIsFine() {
        ScrapedCase disposed = new ScrapedCase(CNR, "HRGRA0", SOHNA, "CS", "1", "2026", List.of("A"), List.of("B"), null,
                null, null, null, null, null, LocalDate.of(2026, 12, 23), null, "Disposed", "DISPOSED", 6, 6, true);
        assertThat(problems(disposed)).isEmpty();
    }

    @Test
    void listOnlyDataIsNeverChecked() {
        assertThat(problems(ScrapedCases.listOnly(CNR, SOHNA))).isEmpty();
    }
}

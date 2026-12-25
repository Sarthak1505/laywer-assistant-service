package org.example.service.jobs;

import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.UncheckedReason;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Which message a lawyer gets at 09:30 for a case still showing a past hearing date. */
class UncheckedRulesTest {

    private static final LocalDate HEARING = LocalDate.of(2026, 12, 23);

    private static Instant ist(LocalDate day, int hour) {
        return day.atTime(hour, 0).atZone(TimeConstants.INDIA).toInstant();
    }

    @Test
    void neverReadSinceTheHearingAndECourtsWasDownSaysSo() {
        assertThat(UncheckedRules.reasonFor(HEARING, ist(HEARING.minusDays(5), 22), "SITE_UNAVAILABLE", HEARING.plusDays(1)))
                .contains(UncheckedReason.ECOURTS_UNAVAILABLE);
    }

    @Test
    void ourOwnProblemsGetTheNeutralMessage() {
        for (String ours : new String[]{"CAPTCHA_NOT_SOLVED", "BLOCKED", "LAYOUT_CHANGED", "UNEXPECTED", "TIMED_OUT"}) {
            assertThat(UncheckedRules.reasonFor(HEARING, null, ours, HEARING.plusDays(1))).contains(UncheckedReason.NOT_FETCHED);
        }
        // no failed job at all (e.g. the job never ran) is also on our side
        assertThat(UncheckedRules.reasonFor(HEARING, null, null, HEARING.plusDays(1))).contains(UncheckedReason.NOT_FETCHED);
    }

    @Test
    void aReadFromBeforeTheHearingDoesNotCount() {   // it couldn't have shown the hearing's result
        assertThat(UncheckedRules.reasonFor(HEARING, ist(HEARING.minusDays(1), 23), null, HEARING.plusDays(1)))
                .contains(UncheckedReason.NOT_FETCHED);
    }

    @Test
    void readButNotPublishedYetIsQuietForTwoDays() {
        Instant readOnHearingNight = ist(HEARING, 22);
        assertThat(UncheckedRules.reasonFor(HEARING, readOnHearingNight, null, HEARING.plusDays(1))).isEmpty();
        assertThat(UncheckedRules.reasonFor(HEARING, readOnHearingNight, null, HEARING.plusDays(2))).isEmpty();
    }

    @Test
    void readButStillNotPublishedOnDayThreeAsksTheLawyerToConfirm() {
        assertThat(UncheckedRules.reasonFor(HEARING, ist(HEARING.plusDays(2), 22), null, HEARING.plusDays(3)))
                .contains(UncheckedReason.NOT_PUBLISHED);
    }

    // ---- after the report was built, a refresh reads the case again ---------------------------

    @Test
    void aFreshReadMakesCouldNotReadRowsUntrueWhateverThePageSays() {
        for (UncheckedReason couldNotRead : new UncheckedReason[]{UncheckedReason.ECOURTS_UNAVAILABLE, UncheckedReason.NOT_FETCHED}) {
            assertThat(UncheckedRules.stillTrueAfterRead(couldNotRead, HEARING, LocalDate.of(2027, 1, 13))).isFalse();  // new date
            assertThat(UncheckedRules.stillTrueAfterRead(couldNotRead, HEARING, HEARING)).isFalse();                    // same date
        }
    }

    @Test
    void notPublishedStaysTrueUntilANewDateArrives() {
        assertThat(UncheckedRules.stillTrueAfterRead(UncheckedReason.NOT_PUBLISHED, HEARING, HEARING)).isTrue();
        assertThat(UncheckedRules.stillTrueAfterRead(UncheckedReason.NOT_PUBLISHED, HEARING, LocalDate.of(2027, 1, 13))).isFalse();
        assertThat(UncheckedRules.stillTrueAfterRead(UncheckedReason.NOT_PUBLISHED, HEARING, null)).isFalse();   // date cleared (e.g. disposed)
    }
}

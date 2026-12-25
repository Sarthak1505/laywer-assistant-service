package org.example.service.jobs;

import org.example.constants.RefreshConstants;
import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.UncheckedReason;
import org.example.service.scraper.ScrapeFailedException.Reason;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * After the morning run, for one case that still shows a past hearing date: should the lawyer be
 * told, and how (LA-11)? Pure: tested without a database.
 */
public final class UncheckedRules {

    private UncheckedRules() {
    }

    /**
     * @param hearingDate    the past hearing the case still shows
     * @param lastCheckedAt  when its detail page was last read (null = never)
     * @param lastFailure    why the lawyer's most recent job failed; null if it succeeded or there was none
     * @param runDate        the morning's court day
     */
    public static Optional<UncheckedReason> reasonFor(LocalDate hearingDate, Instant lastCheckedAt,
                                                      String lastFailure, LocalDate runDate) {
        if (readSinceHearing(hearingDate, lastCheckedAt)) {
            // We saw the page: eCourts simply hasn't published the new date. Normal for a day or two.
            long days = ChronoUnit.DAYS.between(hearingDate, runDate);
            return days >= RefreshConstants.STALE_AFTER_DAYS ? Optional.of(UncheckedReason.NOT_PUBLISHED) : Optional.empty();
        }
        // Never read since the hearing: name eCourts only when it really was eCourts
        return Optional.of(Reason.SITE_UNAVAILABLE.name().equals(lastFailure)
                ? UncheckedReason.ECOURTS_UNAVAILABLE
                : UncheckedReason.NOT_FETCHED);
    }

    /**
     * A case's detail page has just been read. Is its unsent report row still true? "We couldn't
     * read it" (ECOURTS_UNAVAILABLE, NOT_FETCHED) no longer is, whatever the page said. "eCourts
     * hasn't published the date" still is while the case shows the same hearing.
     *
     * @param hearingDate     the hearing the row is about
     * @param nextHearingDate what the case shows now, after the read (null = no date)
     */
    public static boolean stillTrueAfterRead(UncheckedReason reason, LocalDate hearingDate, LocalDate nextHearingDate) {
        return reason == UncheckedReason.NOT_PUBLISHED && hearingDate.equals(nextHearingDate);
    }

    /** Read on or after the hearing day began (IST): a read from before the hearing says nothing about its result. */
    static boolean readSinceHearing(LocalDate hearingDate, Instant lastCheckedAt) {
        return lastCheckedAt != null && !lastCheckedAt.isBefore(hearingDate.atStartOfDay(TimeConstants.INDIA).toInstant());
    }
}

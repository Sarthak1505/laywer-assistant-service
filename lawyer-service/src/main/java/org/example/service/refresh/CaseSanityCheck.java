package org.example.service.refresh;

import org.example.constants.RefreshConstants;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.onboarding.CaseMapper;
import org.example.service.scraper.ScrapedCase;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Refuses scraped data that can't be right before it's saved or sent to a lawyer. A wrong date
 * is worse than no date: anything implausible is kept out and reported for a human to look at,
 * and the stored case stays as it was (so it stays due and is checked again).
 */
public final class CaseSanityCheck {

    private CaseSanityCheck() {
    }

    /** Empty = looks plausible. Otherwise one line per problem. */
    public static List<String> problems(LegalCase stored, ScrapedCase scraped, LocalDate today) {
        List<String> problems = new ArrayList<>();
        if (!scraped.detailsFetched()) {
            return problems;   // list-only data changes no dates or counts
        }
        LocalDate next = scraped.nextHearingDate();
        LocalDate previous = scraped.previousHearingDate();
        if (next != null && previous != null && next.isBefore(previous)) {
            problems.add("next hearing " + next + " is before the previous hearing " + previous);
        }
        if (next != null && next.isAfter(today.plusYears(RefreshConstants.MAX_YEARS_AHEAD))) {
            problems.add("next hearing " + next + " is more than " + RefreshConstants.MAX_YEARS_AHEAD + " years away");
        }
        if (stored.getNextHearingDate() != null && next == null
                && CaseMapper.status(scraped.caseStatus()) == CaseStatus.PENDING) {
            problems.add("a pending case lost its next hearing date (was " + stored.getNextHearingDate() + ")");
        }
        if (decreased(stored.getHearingCount(), scraped.hearingCount())) {
            problems.add("hearing count went down: " + stored.getHearingCount() + " → " + scraped.hearingCount());
        }
        if (decreased(stored.getOrderCount(), scraped.orderCount())) {
            problems.add("order count went down: " + stored.getOrderCount() + " → " + scraped.orderCount());
        }
        return problems;
    }

    /** History and orders only ever grow on eCourts. */
    private static boolean decreased(Integer stored, Integer scraped) {
        return stored != null && scraped != null && scraped < stored;
    }
}

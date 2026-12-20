package org.example.service.refresh;

import org.example.domain.entity.enums.CaseField;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What one refresh found for one lawyer. LA-15 turns changes, new cases and missing cases into
 * WhatsApp messages; waiting, rejected and warnings are for the operator.
 *
 * @param searched false when nothing was due: no browser was opened, no CAPTCHA spent
 */
public record RefreshResult(UUID lawyerId,
                            String lawyerName,
                            Instant refreshedAt,
                            boolean searched,
                            List<String> searchedComplexes,
                            int casesSeen,
                            List<Change> changes,
                            List<CaseRef> newCases,
                            List<CaseRef> missingCases,
                            List<Waiting> waiting,
                            List<Rejected> rejected,
                            List<String> warnings) {

    public record Change(String cnr, String title, CaseField field, String oldValue, String newValue) {
    }

    public record CaseRef(String cnr, String title, LocalDate nextHearingDate) {
    }

    /** Due, searched, but eCourts still shows the old date. Stays due; stale = needs a human look. */
    public record Waiting(String cnr, String title, LocalDate nextHearingDate, long daysSinceHearing, boolean stale) {
    }

    /** Scraped data that failed the sanity check: not saved. */
    public record Rejected(String cnr, List<String> problems) {
    }

    static RefreshResult nothingDue(RefreshPlan plan, Instant now) {
        return new RefreshResult(plan.lawyerId(), plan.lawyerName(), now, false, List.of(), 0,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
}

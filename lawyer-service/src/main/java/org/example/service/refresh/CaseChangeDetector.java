package org.example.service.refresh;

import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseField;
import org.example.domain.entity.enums.CaseStatus;
import org.example.service.onboarding.CaseMapper;
import org.example.service.scraper.ScrapedCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compares a stored case with a fresh scrape and lists what changed. Pure: no database, no
 * saving. Only scrapes whose detail page was opened can be compared: a list-only record has no
 * dates or stage, and "not read" must never look like "removed".
 */
public final class CaseChangeDetector {

    private CaseChangeDetector() {
    }

    public static List<FieldChange> detect(LegalCase stored, ScrapedCase scraped) {
        List<FieldChange> changes = new ArrayList<>();
        if (!scraped.detailsFetched()) {
            return changes;
        }
        compare(changes, CaseField.NEXT_HEARING_DATE, stored.getNextHearingDate(), scraped.nextHearingDate());
        compare(changes, CaseField.CASE_STAGE, stored.getCaseStage(), scraped.caseStage());
        CaseStatus newStatus = CaseMapper.status(scraped.caseStatus());
        compare(changes, CaseField.CASE_STATUS, stored.getCaseStatus(), newStatus);
        compare(changes, CaseField.COURT, court(stored.getCourtName(), stored.getCourtNumber()),
                court(scraped.courtName(), scraped.courtNumber()));
        compare(changes, CaseField.JUDGE, stored.getJudgeName(), scraped.judgeName());
        // Only an increase is news (a new order); a decrease is caught by the sanity check
        if (scraped.orderCount() != null && scraped.orderCount() > orZero(stored.getOrderCount())) {
            changes.add(new FieldChange(CaseField.ORDER_COUNT, String.valueOf(orZero(stored.getOrderCount())),
                    String.valueOf(scraped.orderCount())));
        }
        return changes;
    }

    private static void compare(List<FieldChange> changes, CaseField field, Object oldValue, Object newValue) {
        if (!Objects.equals(text(oldValue), text(newValue))) {
            changes.add(new FieldChange(field, text(oldValue), text(newValue)));
        }
    }

    /** Dates as ISO text ("2027-01-20"), enums by name, blank text as no value. */
    private static String text(Object value) {
        if (value == null) return null;
        String text = value instanceof Enum<?> e ? e.name() : value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static String court(String name, String number) {
        if (name == null && number == null) return null;
        return (name == null ? "" : name.trim()) + (number == null ? "" : " (court no. " + number.trim() + ")");
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}

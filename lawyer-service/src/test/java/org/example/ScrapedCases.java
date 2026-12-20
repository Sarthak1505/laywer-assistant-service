package org.example;

import org.example.service.scraper.ScrapedCase;

import java.time.LocalDate;
import java.util.List;

/** Fake scraper output for tests. Defaults match the stored defaults in RefreshIT, so only what a test changes differs. */
public final class ScrapedCases {

    public static final String COURT = "Civil Judge, Sohna";
    public static final String COURT_NUMBER = "2";
    public static final String JUDGE = "Judge A";

    private ScrapedCases() {
    }

    /** A case whose detail page was opened. */
    public static ScrapedCase detail(String cnr, String complex, String previous, String next, String stage,
                                     int hearings, int orders) {
        return new ScrapedCase(cnr, cnr.substring(0, 6), complex, "CS", "1", "2026",
                List.of("A"), List.of("B"), "Yashdeep Sharma", COURT, COURT_NUMBER, JUDGE,
                null, null, date(previous), date(next), stage, "PENDING", hearings, orders, true);
    }

    /** A case listed by the search whose detail page was skipped. */
    public static ScrapedCase listOnly(String cnr, String complex) {
        return new ScrapedCase(cnr, cnr.substring(0, 6), complex, "CS", "1", "2026",
                List.of("A"), List.of("B"), "Yashdeep Sharma", null, null, null,
                null, null, null, null, null, null, null, null, false);
    }

    private static LocalDate date(String iso) {
        return iso == null ? null : LocalDate.parse(iso);
    }
}

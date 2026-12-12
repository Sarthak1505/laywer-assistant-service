package org.example.service.scraper;

import java.util.List;
import java.util.Set;

/**
 * Fetches an advocate's pending cases from eCourts across one or more court complexes, in one
 * browser session (one CAPTCHA per complex). Each case says which complex it came from.
 * An interface so services can be tested with a fake instead of a browser and a CAPTCHA.
 */
public interface ScraperClient {

    /**
     * @param courtComplexCodes searched in this order, e.g. ["1140024", "1140025"]
     * @param barNumber   "PH/2624/2024"
     * @param skipDetails CNRs whose detail page should not be opened (known cases whose hearing
     *                    hasn't happened yet); they come back with detailsFetched = false
     * @return every pending case found (possibly empty)
     * @throws ScrapeFailedException if the scrape could not complete; nothing should be
     *         concluded from a failed scrape
     */
    List<ScrapedCase> scrapeByBarNumber(String state, String district, List<String> courtComplexCodes, String barNumber,
                                        Set<String> skipDetails);

    /** Every case with full details (onboarding). */
    default List<ScrapedCase> scrapeByBarNumber(String state, String district, List<String> courtComplexCodes, String barNumber) {
        return scrapeByBarNumber(state, district, courtComplexCodes, barNumber, Set.of());
    }
}

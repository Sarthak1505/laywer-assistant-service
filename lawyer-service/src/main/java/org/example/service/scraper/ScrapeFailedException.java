package org.example.service.scraper;

/**
 * A scrape that did not complete. Nothing may be concluded from it: no case is updated,
 * no change is recorded, no message is sent. {@link #reason()} says how to react.
 */
public class ScrapeFailedException extends RuntimeException {

    /** Mirrors the scraper's exit codes (scrapping-service/scrapper/errors.py), plus Java-side failures. */
    public enum Reason {
        UNEXPECTED(1, false),          // a bug in the scraper
        BAD_INPUT(2, false),           // wrong arguments or unknown court complex: fix the request
        SITE_UNAVAILABLE(3, true),     // eCourts down or slow: retry later with backoff
        BLOCKED(4, false),             // eCourts blocked our IP: pause ALL scraping for hours
        LAYOUT_CHANGED(5, false),      // eCourts changed its page: fix the scraper
        CAPTCHA_NOT_SOLVED(6, true),   // not typed in time, or wrong 3 times: retry when someone is there
        TIMED_OUT(-1, true),           // the whole scrape took longer than app.scraper.timeout
        NOT_STARTED(-1, false),        // python or main.py not found: configuration problem
        BAD_OUTPUT(-1, false);         // exit 0 but stdout wasn't valid JSON: a bug

        private final int exitCode;
        private final boolean retryLater;

        Reason(int exitCode, boolean retryLater) {
            this.exitCode = exitCode;
            this.retryLater = retryLater;
        }

        /** True when simply trying again later can succeed (no fix and no long pause needed). */
        public boolean retryLater() {
            return retryLater;
        }

        public static Reason fromExitCode(int exitCode) {
            for (Reason reason : values()) {
                if (reason.exitCode == exitCode) {
                    return reason;
                }
            }
            return UNEXPECTED;
        }
    }

    private final Reason reason;

    public ScrapeFailedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public ScrapeFailedException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}

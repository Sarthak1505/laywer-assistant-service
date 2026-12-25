package org.example.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

/**
 * Typed view of the "app:" block in application.yml. Spring fills these records at startup
 * (court-complex-codes -> courtComplexCodes, "20m" -> Duration), so the rest of the code
 * never reads raw property strings.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Coverage coverage, Scraper scraper, Admin admin, Jobs jobs) {

    /** Where the product works today: one district and its court complexes. */
    public record Coverage(String state, String district, List<String> courtComplexCodes) {
    }

    /** How to start the Python scraper. */
    public record Scraper(String python, String scriptDir, Duration timeout) {
    }

    public record Admin(String token) {
    }

    /**
     * The scheduled runs (LA-11). enabled=false: no worker at all (tests, or a machine where
     * nobody can type CAPTCHAs). keep: how long finished jobs stay in scrape_jobs.
     */
    public record Jobs(boolean enabled, Window night, Window morning, Duration keep) {
    }

    /** A run's window: jobs start from {@code start} (IST, "22:00") until {@code start + length}. */
    public record Window(String start, Duration length) {

        public LocalTime startTime() {
            return LocalTime.parse(start);
        }
    }
}

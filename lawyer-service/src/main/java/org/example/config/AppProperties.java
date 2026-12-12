package org.example.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Typed view of the "app:" block in application.yml. Spring fills these records at startup
 * (court-complex-codes -> courtComplexCodes, "20m" -> Duration), so the rest of the code
 * never reads raw property strings.
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Coverage coverage, Scraper scraper, Admin admin) {

    /** Where the product works today: one district and its court complexes. */
    public record Coverage(String state, String district, List<String> courtComplexCodes) {
    }

    /** How to start the Python scraper. */
    public record Scraper(String python, String scriptDir, Duration timeout) {
    }

    public record Admin(String token) {
    }
}

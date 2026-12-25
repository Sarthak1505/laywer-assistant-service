package org.example.constants;

import java.time.Duration;
import java.util.List;

/** The job queue's retry rules (LA-11), by the reason a refresh failed. */
public final class JobConstants {

    private JobConstants() {
        // constants only
    }

    /** eCourts down or too slow: wait longer each time, then give up for this run. */
    public static final List<Duration> SITE_DOWN_RETRY_DELAYS =
            List.of(Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(45));

    /** Nobody typed the CAPTCHA (or it was wrong 3 times): try again a little later. */
    public static final Duration CAPTCHA_RETRY_DELAY = Duration.ofMinutes(10);
    public static final int CAPTCHA_RETRIES = 3;

    /** A bug in the scraper: maybe a one-off, so try twice more. */
    public static final Duration UNEXPECTED_RETRY_DELAY = Duration.ofMinutes(5);
    public static final int UNEXPECTED_RETRIES = 2;

    /** eCourts blocked our IP: nothing is scraped for this long. */
    public static final Duration BLOCKED_PAUSE = Duration.ofHours(4);

    /** How often the worker looks for work (also how soon a new run starts after its start time). */
    public static final String POLL_INTERVAL = "PT30S";
}

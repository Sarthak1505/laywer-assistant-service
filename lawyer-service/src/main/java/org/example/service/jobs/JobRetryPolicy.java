package org.example.service.jobs;

import org.example.constants.JobConstants;
import org.example.service.scraper.ScrapeFailedException.Reason;

import java.time.Instant;

/**
 * What to do after a failed refresh, by reason (LA-11). Pure: tested without a queue or a clock.
 */
public final class JobRetryPolicy {

    /**
     * @param retryAt       when to try this job again; null = give up (FAILED)
     * @param pauseAllUntil non-null = no job at all may start before then (eCourts blocked us)
     * @param alert         a developer must look (logged as ALERT until LA-33 sends real alerts)
     */
    public record Decision(Instant retryAt, Instant pauseAllUntil, boolean alert) {

        public boolean giveUp() {
            return retryAt == null;
        }
    }

    private JobRetryPolicy() {
    }

    /** @param attempts how many times this job has run, including the one that just failed */
    public static Decision decide(Reason reason, int attempts, Instant now) {
        return switch (reason) {
            case SITE_UNAVAILABLE, TIMED_OUT -> attempts <= JobConstants.SITE_DOWN_RETRY_DELAYS.size()
                    ? retry(now.plus(JobConstants.SITE_DOWN_RETRY_DELAYS.get(attempts - 1)))
                    : giveUp(false);
            case CAPTCHA_NOT_SOLVED -> attempts <= JobConstants.CAPTCHA_RETRIES
                    ? retry(now.plus(JobConstants.CAPTCHA_RETRY_DELAY))
                    : giveUp(false);
            case BLOCKED -> {
                Instant until = now.plus(JobConstants.BLOCKED_PAUSE);
                yield new Decision(until, until, true);
            }
            case UNEXPECTED -> attempts <= JobConstants.UNEXPECTED_RETRIES
                    ? retry(now.plus(JobConstants.UNEXPECTED_RETRY_DELAY))
                    : giveUp(true);
            // Retrying can't help: wrong input, eCourts changed its page, scraper missing or broken
            case BAD_INPUT, LAYOUT_CHANGED, NOT_STARTED, BAD_OUTPUT -> giveUp(true);
        };
    }

    private static Decision retry(Instant at) {
        return new Decision(at, null, false);
    }

    private static Decision giveUp(boolean alert) {
        return new Decision(null, null, alert);
    }
}

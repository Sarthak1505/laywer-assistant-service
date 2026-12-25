package org.example.domain.entity.enums;

/** Where a scrape job is: PENDING → RUNNING → DONE or FAILED, back to PENDING for a retry. */
public enum JobStatus {
    PENDING,   // waiting for the worker (also between retries)
    RUNNING,   // the worker is scraping this lawyer now
    DONE,      // refreshed; the result summary is saved
    FAILED,    // gave up: too many tries, or retrying can't help (bad input, page layout changed)
    EXPIRED    // the run's window closed before it could run; the next run picks the lawyer up again
}

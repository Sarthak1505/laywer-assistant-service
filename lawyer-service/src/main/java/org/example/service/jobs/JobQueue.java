package org.example.service.jobs;

import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.enums.RunType;
import org.example.domain.repository.LawyerDueSummary;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The scrape job queue (LA-11). Postgres today (PostgresJobQueue); the worker only sees this
 * interface, so a message queue could replace it later without touching the worker.
 */
public interface JobQueue {

    /** One PENDING job per lawyer, unless they already have an open one. Returns how many were added. */
    int enqueue(RunType runType, LocalDate runDate, Instant deadline, List<LawyerDueSummary> lawyers, Instant now);

    /**
     * Discovery jobs (LA-12), one per lawyer unless they already have an open discovery job.
     * {@code courtComplexCodes} null = each lawyer's courts as they are when the job runs.
     */
    int enqueueDiscovery(LocalDate runDate, Instant deadline, List<UUID> lawyerIds, List<String> courtComplexCodes, Instant now);

    /** Takes the next ready job (most overdue first) and marks it RUNNING; empty if none is ready. */
    Optional<ScrapeJob> claimNext(Instant now);

    void complete(UUID jobId, Map<String, Object> result, Instant now);

    /** Back to PENDING, to run again at {@code at}. */
    void retry(UUID jobId, String reason, String error, Instant at);

    void fail(UUID jobId, String reason, String error, Instant now);

    /** No pending job starts before {@code until}. */
    void pauseAll(Instant until);

    /** PENDING jobs whose window closed become EXPIRED. Returns how many. */
    int expireOverdue(Instant now);

    /** Jobs left RUNNING by a crash go back to PENDING. Call once at startup. */
    int resetInterrupted();

    int deleteCreatedBefore(Instant before);
}

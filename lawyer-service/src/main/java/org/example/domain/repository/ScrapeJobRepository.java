package org.example.domain.repository;

import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.enums.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The job queue's SQL (LA-11). Used through PostgresJobQueue, never directly by the worker. */
public interface ScrapeJobRepository extends JpaRepository<ScrapeJob, UUID> {

    /**
     * Adds a PENDING job unless the lawyer already has an open one of the same kind (refresh or
     * discovery: the partial unique index uq_scrape_jobs_open_per_lawyer). Returns 1 if added, 0 if not.
     *
     * @param courtComplexCodes comma-separated (discovery only), or null: a plain string binds
     *                          the same way whether it is null or not, unlike a Java array
     */
    @Modifying
    @Query(value = """
            INSERT INTO scrape_jobs (lawyer_id, run_type, run_date, status, priority_date, attempts,
                                     next_attempt_at, deadline, created_at, court_complex_codes)
            VALUES (:lawyerId, :runType, :runDate, 'PENDING', :priorityDate, 0, :now, :deadline, :now,
                    string_to_array(CAST(:courtComplexCodes AS text), ','))
            ON CONFLICT (lawyer_id, (run_type = 'DISCOVERY')) WHERE status IN ('PENDING', 'RUNNING') DO NOTHING
            """, nativeQuery = true)
    int enqueue(@Param("lawyerId") UUID lawyerId, @Param("runType") String runType, @Param("runDate") LocalDate runDate,
                @Param("priorityDate") LocalDate priorityDate, @Param("courtComplexCodes") String courtComplexCodes,
                @Param("now") Instant now, @Param("deadline") Instant deadline);

    /**
     * The next job to run: due now, window still open, most overdue first. Locks the row
     * (SKIP LOCKED: a second worker would take the next one instead of waiting). Call in a transaction.
     */
    @Query(value = """
            SELECT id FROM scrape_jobs
            WHERE status = 'PENDING' AND next_attempt_at <= :now AND deadline > :now
            ORDER BY priority_date NULLS LAST, created_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<UUID> lockNextReady(@Param("now") Instant now);

    /** "Blocked by eCourts": no pending job starts before {@code until}. */
    @Modifying
    @Query("UPDATE ScrapeJob j SET j.nextAttemptAt = :until WHERE j.status = :pending AND j.nextAttemptAt < :until")
    int postponePending(@Param("until") Instant until, @Param("pending") JobStatus pending);

    /** Pending jobs whose window has closed. */
    @Modifying
    @Query("""
            UPDATE ScrapeJob j SET j.status = :expired, j.finishedAt = :now
            WHERE j.status = :pending AND j.deadline <= :now
            """)
    int expireOverdue(@Param("now") Instant now, @Param("pending") JobStatus pending, @Param("expired") JobStatus expired);

    /** After a crash or restart: there is only one worker, so anything RUNNING was interrupted. */
    @Modifying
    @Query("UPDATE ScrapeJob j SET j.status = :pending WHERE j.status = :running")
    int resetInterrupted(@Param("running") JobStatus running, @Param("pending") JobStatus pending);

    @Modifying
    @Query("DELETE FROM ScrapeJob j WHERE j.createdAt < :before")
    int deleteCreatedBefore(@Param("before") Instant before);

    List<ScrapeJob> findByRunDateOrderByCreatedAt(LocalDate runDate);

    List<ScrapeJob> findByRunDateInOrderByCreatedAt(Collection<LocalDate> runDates);
}

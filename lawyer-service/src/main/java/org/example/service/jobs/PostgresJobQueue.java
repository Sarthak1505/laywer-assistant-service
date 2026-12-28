package org.example.service.jobs;

import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.enums.JobStatus;
import org.example.domain.entity.enums.RunType;
import org.example.domain.repository.LawyerDueSummary;
import org.example.domain.repository.ScrapeJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The job queue as a table (scrape_jobs). Every method is one short transaction. */
@Service
public class PostgresJobQueue implements JobQueue {

    private final ScrapeJobRepository repository;

    public PostgresJobQueue(ScrapeJobRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public int enqueue(RunType runType, LocalDate runDate, Instant deadline, List<LawyerDueSummary> lawyers, Instant now) {
        int added = 0;
        for (LawyerDueSummary lawyer : lawyers) {
            added += repository.enqueue(lawyer.lawyerId(), runType.name(), runDate, lawyer.oldestDueDate(), null, now, deadline);
        }
        return added;
    }

    @Override
    @Transactional
    public int enqueueDiscovery(LocalDate runDate, Instant deadline, List<UUID> lawyerIds, List<String> courtComplexCodes,
                                Instant now) {
        String codes = courtComplexCodes == null ? null : String.join(",", courtComplexCodes);
        int added = 0;
        for (UUID lawyerId : lawyerIds) {
            // no priority date: after every due-date refresh that is waiting (NULLS LAST)
            added += repository.enqueue(lawyerId, RunType.DISCOVERY.name(), runDate, null, codes, now, deadline);
        }
        return added;
    }

    @Override
    @Transactional
    public Optional<ScrapeJob> claimNext(Instant now) {
        return repository.lockNextReady(now).flatMap(repository::findById).map(job -> {
            job.setStatus(JobStatus.RUNNING);
            job.setAttempts(job.getAttempts() + 1);
            job.setStartedAt(now);
            return job;   // saved on commit; the worker scrapes after this transaction has ended
        });
    }

    @Override
    @Transactional
    public void complete(UUID jobId, Map<String, Object> result, Instant now) {
        repository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.DONE);
            job.setResult(result);
            job.setFinishedAt(now);
        });
    }

    @Override
    @Transactional
    public void retry(UUID jobId, String reason, String error, Instant at) {
        repository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.PENDING);
            job.setNextAttemptAt(at);
            job.setLastReason(reason);
            job.setLastError(error);
        });
    }

    @Override
    @Transactional
    public void fail(UUID jobId, String reason, String error, Instant now) {
        repository.findById(jobId).ifPresent(job -> {
            job.setStatus(JobStatus.FAILED);
            job.setLastReason(reason);
            job.setLastError(error);
            job.setFinishedAt(now);
        });
    }

    @Override
    @Transactional
    public void pauseAll(Instant until) {
        repository.postponePending(until, JobStatus.PENDING);
    }

    @Override
    @Transactional
    public int expireOverdue(Instant now) {
        return repository.expireOverdue(now, JobStatus.PENDING, JobStatus.EXPIRED);
    }

    @Override
    @Transactional
    public int resetInterrupted() {
        return repository.resetInterrupted(JobStatus.RUNNING, JobStatus.PENDING);
    }

    @Override
    @Transactional
    public int deleteCreatedBefore(Instant before) {
        return repository.deleteCreatedBefore(before);
    }
}

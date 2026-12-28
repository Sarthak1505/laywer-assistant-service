package org.example.service.jobs;

import org.example.domain.entity.Lawyer;
import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.enums.JobStatus;
import org.example.domain.entity.enums.RunType;
import org.example.domain.repository.LawyerRepository;
import org.example.domain.repository.ScrapeJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** "What happened last night?": a day's jobs with the lawyer's name (GET /v1/admin/jobs). */
@Service
public class JobStatusService {

    public record JobView(UUID id, UUID lawyerId, String lawyerName, RunType runType, LocalDate runDate,
                          JobStatus status, int attempts, LocalDate priorityDate, Instant nextAttemptAt,
                          Instant deadline, String lastReason, String lastError, Map<String, Object> result,
                          Instant createdAt, Instant startedAt, Instant finishedAt, List<String> courtComplexCodes) {
    }

    private final ScrapeJobRepository jobRepository;
    private final LawyerRepository lawyerRepository;
    private final Clock clock;

    public JobStatusService(ScrapeJobRepository jobRepository, LawyerRepository lawyerRepository, Clock clock) {
        this.jobRepository = jobRepository;
        this.lawyerRepository = lawyerRepository;
        this.clock = clock;
    }

    /** {@code runDate} null = today. */
    @Transactional(readOnly = true)
    public List<JobView> jobs(LocalDate runDate) {
        List<ScrapeJob> jobs = jobRepository.findByRunDateOrderByCreatedAt(runDate != null ? runDate : LocalDate.now(clock));
        Map<UUID, String> names = lawyerRepository.findAllById(jobs.stream().map(ScrapeJob::getLawyerId).distinct().toList())
                .stream().collect(Collectors.toMap(Lawyer::getId, Lawyer::getName, (a, b) -> a));
        return jobs.stream().map(job -> new JobView(job.getId(), job.getLawyerId(), names.get(job.getLawyerId()),
                job.getRunType(), job.getRunDate(), job.getStatus(), job.getAttempts(), job.getPriorityDate(),
                job.getNextAttemptAt(), job.getDeadline(), job.getLastReason(), job.getLastError(), job.getResult(),
                job.getCreatedAt(), job.getStartedAt(), job.getFinishedAt(), job.getCourtComplexCodes())).toList();
    }
}

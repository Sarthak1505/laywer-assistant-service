package org.example.service.jobs;

import org.example.config.AppProperties;
import org.example.constants.JobConstants;
import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.enums.RunType;
import org.example.domain.repository.LawyerDueSummary;
import org.example.domain.repository.ScrapeRunRepository;
import org.example.service.notifications.NotificationService;
import org.example.service.refresh.LawyerNotFoundException;
import org.example.service.refresh.RefreshPlanner;
import org.example.service.refresh.RefreshResult;
import org.example.service.refresh.RefreshService;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The one worker (LA-11). Every 30 seconds: start a scheduled run if its window has opened,
 * expire jobs whose window closed, build the morning report after 09:30 and queue its messages, then run ready jobs
 * one at a time: date refreshes and the Sunday discovery (LA-12). One browser at a time: polite
 * to eCourts, one CAPTCHA on screen.
 *
 * Runs only while @EnableScheduling is on (config/SchedulingConfig, app.jobs.enabled).
 */
@Service
public class JobWorker {

    private static final Logger LOGGER = LoggerFactory.getLogger(JobWorker.class);

    private final JobQueue queue;
    private final JobSchedule schedule;
    private final ScrapeRunRepository runs;
    private final RefreshPlanner planner;
    private final RefreshService refreshService;
    private final UncheckedReportService reportService;
    private final NotificationService notifications;
    private final AppProperties properties;
    private final Clock clock;
    private boolean interruptedJobsReset;

    public JobWorker(JobQueue queue, JobSchedule schedule, ScrapeRunRepository runs, RefreshPlanner planner,
                     RefreshService refreshService, UncheckedReportService reportService,
                     NotificationService notifications, AppProperties properties, Clock clock) {
        this.queue = queue;
        this.schedule = schedule;
        this.runs = runs;
        this.planner = planner;
        this.refreshService = refreshService;
        this.reportService = reportService;
        this.notifications = notifications;
        this.properties = properties;
        this.clock = clock;
    }

    /** Spring calls this; fixedDelay = the next tick starts 30 s after this one ends, never overlapping. */
    @Scheduled(fixedDelayString = JobConstants.POLL_INTERVAL, initialDelayString = JobConstants.POLL_INTERVAL)
    public void tick() {
        try {
            prepare(Instant.now(clock));
            processReadyJobs();
        } catch (RuntimeException e) {
            LOGGER.error("Job worker tick failed; trying again on the next tick", e);   // e.g. the database is down
        }
    }

    /** Everything except scraping: run starts, expiry, the morning report. Separate so tests can pass any time. */
    void prepare(Instant now) {
        resetInterruptedOnce();
        startScheduledRun(now);
        int expired = queue.expireOverdue(now);
        if (expired > 0) {
            LOGGER.warn("{} job(s) expired: their window closed before they could run", expired);
        }
        buildFinishedMorningReports(now);
    }

    /** Refreshes ready lawyers one after another until none is ready. */
    void processReadyJobs() {
        while (true) {
            Instant now = Instant.now(clock);   // fresh each time: a refresh can take many minutes
            ScrapeJob job = queue.claimNext(now).orElse(null);
            if (job == null) {
                return;
            }
            run(job);
        }
    }

    /** "Run it now" (admin API): today's jobs of this type, with a window as long as the scheduled one. */
    public EnqueueResult enqueueNow(RunType runType) {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        return enqueue(runType, today, schedule.manualDeadline(runType, now), now);
    }

    public record EnqueueResult(RunType runType, LocalDate runDate, int lawyersDue, int added, Instant deadline) {
    }

    private void resetInterruptedOnce() {
        if (!interruptedJobsReset) {
            int reset = queue.resetInterrupted();
            if (reset > 0) {
                LOGGER.warn("{} job(s) were RUNNING when the app stopped; back to PENDING", reset);
            }
            interruptedJobsReset = true;
        }
    }

    private void startScheduledRun(Instant now) {
        schedule.activeRun(now).ifPresent(run -> {
            if (runs.markStarted(run.runType(), run.runDate(), now)) {   // only the first tick in the window
                enqueue(run.runType(), run.runDate(), run.deadline(), now);
                queue.deleteCreatedBefore(now.minus(properties.jobs().keep()));
            }
        });
    }

    private EnqueueResult enqueue(RunType runType, LocalDate runDate, Instant deadline, Instant now) {
        if (runType == RunType.DISCOVERY) {
            return enqueueDiscovery(runDate, deadline, now);
        }
        List<LawyerDueSummary> due = planner.lawyersWithDueCases(JobSchedule.dueBy(runType, runDate));
        int added = queue.enqueue(runType, runDate, deadline, due, now);
        LOGGER.info("{} run for {}: {} lawyer(s) due, {} job(s) added, no new job after {}",
                runType, runDate, due.size(), added, deadline);
        return new EnqueueResult(runType, runDate, due.size(), added, deadline);
    }

    /** Sunday: every active lawyer, all their courts (lawyersDue = how many lawyers were picked). */
    private EnqueueResult enqueueDiscovery(LocalDate runDate, Instant deadline, Instant now) {
        List<UUID> lawyers = planner.lawyersForDiscovery();
        int added = queue.enqueueDiscovery(runDate, deadline, lawyers, null, now);
        LOGGER.info("DISCOVERY run for {}: {} lawyer(s), {} job(s) added, no new job after {}",
                runDate, lawyers.size(), added, deadline);
        return new EnqueueResult(RunType.DISCOVERY, runDate, lawyers.size(), added, deadline);
    }

    private void buildFinishedMorningReports(Instant now) {
        for (ScrapeRunRepository.StartedRun run : runs.unreported(RunType.MORNING)) {
            if (!now.isBefore(schedule.deadline(RunType.MORNING, run.runDate()))) {
                reportService.build(run.runDate(), now);
                notifications.uncheckedReport(run.runDate(), now);   // the 9:30 messages (LA-15)
                runs.markReported(RunType.MORNING, run.runDate(), now);
            }
        }
    }

    private void run(ScrapeJob job) {
        LOGGER.info("Job {}: lawyer {} ({} run, attempt {})", job.getId(), job.getLawyerId(),
                job.getRunType(), job.getAttempts());
        try {
            RefreshResult result = job.getRunType() == RunType.DISCOVERY
                    ? refreshService.discover(job.getLawyerId(), job.getCourtComplexCodes())
                    : refreshService.refresh(job.getLawyerId(), JobSchedule.dueBy(job.getRunType(), job.getRunDate()));
            queue.complete(job.getId(), summary(result), Instant.now(clock));
        } catch (ScrapeFailedException e) {
            failed(job, e.reason(), e.getMessage());
        } catch (LawyerNotFoundException e) {
            queue.fail(job.getId(), "LAWYER_NOT_FOUND", e.getMessage(), Instant.now(clock));
        } catch (RuntimeException e) {
            LOGGER.error("Job {} failed unexpectedly", job.getId(), e);
            failed(job, Reason.UNEXPECTED, e.toString());
        }
    }

    private void failed(ScrapeJob job, Reason reason, String error) {
        Instant now = Instant.now(clock);
        JobRetryPolicy.Decision decision = JobRetryPolicy.decide(reason, job.getAttempts(), now);
        if (decision.pauseAllUntil() != null) {
            queue.pauseAll(decision.pauseAllUntil());
            LOGGER.error("ALERT: eCourts blocked us; no scraping until {}", decision.pauseAllUntil());
        }
        if (decision.giveUp()) {
            queue.fail(job.getId(), reason.name(), error, now);
        } else {
            queue.retry(job.getId(), reason.name(), error, decision.retryAt());
        }
        if (decision.alert()) {
            LOGGER.error("ALERT: job {} for lawyer {} failed ({}): {}", job.getId(), job.getLawyerId(), reason, error);
        } else {
            LOGGER.warn("Job {} failed ({}), {}", job.getId(), reason,
                    decision.giveUp() ? "giving up for this run" : "retrying at " + decision.retryAt());
        }
    }

    /** What the job row keeps: the counts, not every case (the details are in case_history). */
    static Map<String, Object> summary(RefreshResult result) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("searched", result.searched());
        summary.put("searchedComplexes", result.searchedComplexes());
        summary.put("casesSeen", result.casesSeen());
        summary.put("changes", result.changes().size());
        summary.put("newCases", result.newCases().size());
        summary.put("missingCases", result.missingCases().size());
        summary.put("waiting", result.waiting().size());
        summary.put("rejected", result.rejected().size());
        summary.put("warnings", result.warnings());
        return summary;
    }
}

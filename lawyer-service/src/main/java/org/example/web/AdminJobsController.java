package org.example.web;

import org.example.constants.SecurityConstants;
import org.example.domain.entity.enums.RunType;
import org.example.service.jobs.JobStatusService;
import org.example.service.jobs.JobStatusService.JobView;
import org.example.service.jobs.JobWorker;
import org.example.service.jobs.JobWorker.EnqueueResult;
import org.example.service.jobs.UncheckedReport;
import org.example.service.jobs.UncheckedReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The job queue for the operator (LA-11): what ran, run something now, and the morning's
 * "couldn't check" list. Dates are court days (IST), e.g. ?date=2026-12-23; omitted = today.
 */
@RestController
@RequestMapping("/v1/admin")
@PreAuthorize(SecurityConstants.HAS_ROLE_ADMIN)
public class AdminJobsController {

    private final JobStatusService jobStatusService;
    private final JobWorker worker;
    private final UncheckedReportService reportService;
    private final Clock clock;

    public AdminJobsController(JobStatusService jobStatusService, JobWorker worker,
                               UncheckedReportService reportService, Clock clock) {
        this.jobStatusService = jobStatusService;
        this.worker = worker;
        this.reportService = reportService;
        this.clock = clock;
    }

    @GetMapping("/jobs")
    public List<JobView> jobs(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return jobStatusService.jobs(date);
    }

    /** Queues today's NIGHT or MORNING jobs now; the worker starts them within 30 s. For testing and catching up. */
    @PostMapping("/jobs/enqueue")
    public EnqueueResult enqueue(@RequestParam RunType run) {
        return worker.enqueueNow(run);
    }

    @GetMapping("/unchecked")
    public UncheckedReport unchecked(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reportService.report(date);
    }

    /** Builds the report now instead of waiting for 09:30 (adds nothing already there), then returns it. */
    @PostMapping("/unchecked")
    public UncheckedReport buildUnchecked(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate day = date != null ? date : LocalDate.now(clock);
        reportService.build(day, Instant.now(clock));
        return reportService.report(day);
    }
}

package org.example.service.jobs;

import org.example.constants.CaseConstants;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.ScrapeJob;
import org.example.domain.entity.UncheckedCase;
import org.example.domain.entity.enums.JobStatus;
import org.example.domain.entity.enums.RunType;
import org.example.domain.entity.enums.UncheckedReason;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.ScrapeJobRepository;
import org.example.domain.repository.UncheckedCaseRepository;
import org.example.domain.repository.UncheckedRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * When the morning run closes (09:30): every case whose new date a lawyer still doesn't have,
 * saved with the reason (LA-11). LA-15 sends the messages from unchecked_cases.
 */
@Service
public class UncheckedReportService {

    private static final Logger LOGGER = LoggerFactory.getLogger(UncheckedReportService.class);

    private final LawyerCaseRepository lawyerCaseRepository;
    private final ScrapeJobRepository jobRepository;
    private final UncheckedCaseRepository uncheckedRepository;
    private final Clock clock;

    public UncheckedReportService(LawyerCaseRepository lawyerCaseRepository, ScrapeJobRepository jobRepository,
                                  UncheckedCaseRepository uncheckedRepository, Clock clock) {
        this.lawyerCaseRepository = lawyerCaseRepository;
        this.jobRepository = jobRepository;
        this.uncheckedRepository = uncheckedRepository;
        this.clock = clock;
    }

    /** Builds the report for {@code runDate}. Safe to call twice: rows already saved are not added again. */
    @Transactional
    public int build(LocalDate runDate, Instant now) {
        Map<UUID, String> lastFailures = lastFailureByLawyer(runDate);
        int added = 0;
        for (LawyerCase link : lawyerCaseRepository.findTrackedWithHearingBefore(runDate, CaseConstants.CLOSED_STATUSES)) {
            if (addIfUnchecked(link, lastFailures.get(link.getLawyer().getId()), runDate, now)) {
                added++;
            }
        }
        LOGGER.info("Morning report for {}: {} case(s) without a new date", runDate, added);
        return added;
    }

    /** The report as saved, grouped per lawyer and reason. {@code runDate} null = today. */
    @Transactional(readOnly = true)
    public UncheckedReport report(LocalDate runDate) {
        LocalDate date = runDate != null ? runDate : LocalDate.now(clock);
        Map<UUID, UncheckedReport.LawyerEntry> byLawyer = new LinkedHashMap<>();
        for (UncheckedRow row : uncheckedRepository.findRows(date)) {
            UncheckedReport.LawyerEntry entry = byLawyer.computeIfAbsent(row.lawyerId(), id ->
                    new UncheckedReport.LawyerEntry(id, row.lawyerName(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>()));
            UncheckedReport.CaseLine line = new UncheckedReport.CaseLine(row.cnr(), row.title(), row.hearingDate());
            switch (row.reason()) {
                case ECOURTS_UNAVAILABLE -> entry.ecourtsUnavailable().add(line);
                case NOT_PUBLISHED -> entry.notPublished().add(line);
                case NOT_FETCHED -> entry.notFetched().add(line);
            }
        }
        return new UncheckedReport(date, List.copyOf(byLawyer.values()));
    }

    private boolean addIfUnchecked(LawyerCase link, String lastFailure, LocalDate runDate, Instant now) {
        LegalCase legalCase = link.getLegalCase();
        UUID lawyerId = link.getLawyer().getId();
        Optional<UncheckedReason> reason = UncheckedRules.reasonFor(legalCase.getNextHearingDate(),
                legalCase.getLastCheckedAt(), lastFailure, runDate);
        if (reason.isEmpty() || uncheckedRepository.existsByLawyerIdAndCaseIdAndRunDate(lawyerId, legalCase.getId(), runDate)) {
            return false;
        }
        if (reason.get() == UncheckedReason.NOT_PUBLISHED && uncheckedRepository.existsByLawyerIdAndCaseIdAndHearingDateAndReason(
                lawyerId, legalCase.getId(), legalCase.getNextHearingDate(), UncheckedReason.NOT_PUBLISHED)) {
            return false;   // told once per hearing, not every morning
        }
        uncheckedRepository.save(UncheckedCase.builder().lawyerId(lawyerId).caseId(legalCase.getId()).runDate(runDate)
                .hearingDate(legalCase.getNextHearingDate()).reason(reason.get()).createdAt(now).build());
        return true;
    }

    /**
     * Each lawyer's most recent date refresh of last night or this morning: its failure reason, or
     * no entry if it succeeded. Jobs come back oldest first, so later ones overwrite earlier ones.
     * Discovery jobs (LA-12) don't count: the report is about the date refreshes.
     */
    private Map<UUID, String> lastFailureByLawyer(LocalDate runDate) {
        Map<UUID, ScrapeJob> latest = new HashMap<>();
        for (ScrapeJob job : jobRepository.findByRunDateInOrderByCreatedAt(List.of(runDate.minusDays(1), runDate))) {
            if (job.getRunType() != RunType.DISCOVERY) {
                latest.put(job.getLawyerId(), job);
            }
        }
        Map<UUID, String> failures = new HashMap<>();
        latest.forEach((lawyerId, job) -> {
            if (job.getStatus() != JobStatus.DONE && job.getLastReason() != null) {
                failures.put(lawyerId, job.getLastReason());
            }
        });
        return failures;
    }
}

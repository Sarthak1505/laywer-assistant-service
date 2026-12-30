package org.example.service.refresh;

import org.example.constants.RefreshConstants;
import org.example.domain.entity.CaseHistory;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LawyerComplexSearch;
import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.CaseField;
import org.example.domain.repository.CaseHistoryRepository;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LawyerComplexSearchRepository;
import org.example.domain.repository.LawyerRepository;
import org.example.domain.repository.LegalCaseRepository;
import org.example.service.jobs.UncheckedCaseResolver;
import org.example.service.notifications.NotificationService;
import org.example.service.onboarding.CaseMapper;
import org.example.service.refresh.RefreshResult.CaseRef;
import org.example.service.refresh.RefreshResult.Change;
import org.example.service.refresh.RefreshResult.Rejected;
import org.example.service.refresh.RefreshResult.Waiting;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.example.util.ValidationUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * LA-10: refresh one lawyer. Runs tonight's plan (LA-9) through the scraper, then compares what
 * eCourts shows with what we stored: changed facts go to case_history, new cases are linked,
 * cases that disappeared are marked. Called only by the job worker (LA-11, LA-12), so there
 * is never a second browser.
 */
@Service
public class RefreshService {

    private static final Logger LOGGER = LoggerFactory.getLogger(RefreshService.class);

    private final RefreshPlanner planner;
    private final LawyerRepository lawyerRepository;
    private final LegalCaseRepository legalCaseRepository;
    private final LawyerCaseRepository lawyerCaseRepository;
    private final CaseHistoryRepository caseHistoryRepository;
    private final LawyerComplexSearchRepository complexSearchRepository;
    private final ScraperClient scraper;
    private final CaseMapper caseMapper;
    private final UncheckedCaseResolver uncheckedResolver;
    private final NotificationService notifications;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public RefreshService(RefreshPlanner planner, LawyerRepository lawyerRepository,
                          LegalCaseRepository legalCaseRepository, LawyerCaseRepository lawyerCaseRepository,
                          CaseHistoryRepository caseHistoryRepository, LawyerComplexSearchRepository complexSearchRepository,
                          ScraperClient scraper, CaseMapper caseMapper, UncheckedCaseResolver uncheckedResolver,
                          NotificationService notifications, PlatformTransactionManager transactionManager, Clock clock) {
        this.planner = planner;
        this.lawyerRepository = lawyerRepository;
        this.legalCaseRepository = legalCaseRepository;
        this.lawyerCaseRepository = lawyerCaseRepository;
        this.caseHistoryRepository = caseHistoryRepository;
        this.complexSearchRepository = complexSearchRepository;
        this.scraper = scraper;
        this.caseMapper = caseMapper;
        this.uncheckedResolver = uncheckedResolver;
        this.notifications = notifications;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** Tonight's refresh: cases with a hearing today or earlier. */
    public RefreshResult refresh(UUID lawyerId) {
        return refresh(lawyerId, LocalDate.now(clock));
    }

    /** A refresh of the cases due by {@code dueBy} (the morning catch-up passes yesterday). */
    public RefreshResult refresh(UUID lawyerId, LocalDate dueBy) {
        return run(planner.planFor(lawyerId, dueBy));   // loads the lawyer once; 404 if unknown
    }

    /**
     * New-case discovery (LA-12): search {@code courtComplexCodes} (null = all the lawyer's courts)
     * even if nothing is due. Same comparison and saving as a refresh: new cases are linked,
     * cases that disappeared are marked missing.
     */
    public RefreshResult discover(UUID lawyerId, List<String> courtComplexCodes) {
        return run(planner.discoveryPlanFor(lawyerId, courtComplexCodes));
    }

    private RefreshResult run(RefreshPlan plan) {
        if (plan.complexesToSearch().isEmpty()) {
            return RefreshResult.nothingDue(plan, Instant.now(clock));   // no browser, no CAPTCHA
        }

        // 1. Scrape with NO transaction open (minutes, one CAPTCHA per complex). A failure throws
        //    and nothing is saved: the cases stay due and are tried again.
        List<ScrapedCase> scraped = scraper.scrapeByBarNumber(plan.state(), plan.district(),
                plan.complexesToSearch(), plan.barNumber(), Set.copyOf(plan.skipDetails()));

        // 2. Compare and save in one short transaction: all of this lawyer's updates, or none.
        return transactions.execute(status -> apply(plan, scraped));
    }

    private RefreshResult apply(RefreshPlan plan, List<ScrapedCase> scrapedCases) {
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        // The lawyer was read once, by the planner. Here we only need it as the target of new links:
        // getReferenceById gives that without a query. Its columns are updated directly (recordRefresh).
        Lawyer lawyer = lawyerRepository.getReferenceById(plan.lawyerId());
        // Sorted by CNR, so lists built from it (missing cases) come out in the same order every time
        Map<String, LawyerCase> linksByCnr = lawyerCaseRepository.findAllWithCase(plan.lawyerId()).stream()
                .collect(Collectors.toMap(link -> link.getLegalCase().getCnr(), Function.identity(),
                        (first, second) -> first, TreeMap::new));
        Map<String, ScrapedCase> scrapedByCnr = validAndUnique(scrapedCases);

        List<Change> changes = new ArrayList<>();
        List<CaseRef> newCases = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        List<LegalCase> readCases = new ArrayList<>();
        for (ScrapedCase scraped : scrapedByCnr.values()) {
            LawyerCase link = linksByCnr.get(scraped.cnr());
            LegalCase saved = link == null
                    ? addNewCase(lawyer, scraped, today, now, newCases, rejected)
                    : updateKnownCase(link, scraped, today, now, changes, rejected);
            if (saved != null && scraped.detailsFetched()) {
                readCases.add(saved);
            }
        }
        uncheckedResolver.casesRead(readCases, now);   // the morning report must not say "couldn't fetch" about these

        List<String> warnings = new ArrayList<>();
        List<CaseRef> missing = markMissing(plan, linksByCnr, scrapedByCnr, now, warnings);
        List<Waiting> waiting = stillWaiting(plan, linksByCnr, today);
        recordSearches(lawyer, plan.complexesToSearch(), now);
        updateLawyer(plan.lawyerId(), newCases, now);

        LOGGER.info("Refreshed {} ({}): searched {}, {} case(s) seen, {} change(s), {} new, {} missing, {} waiting, {} rejected",
                plan.lawyerName(), plan.barNumber(), plan.complexesToSearch(), scrapedByCnr.size(),
                changes.size(), newCases.size(), missing.size(), waiting.size(), rejected.size());
        warnings.forEach(warning -> LOGGER.warn("{}: {}", plan.barNumber(), warning));
        return new RefreshResult(plan.lawyerId(), plan.lawyerName(), now, true, plan.complexesToSearch(),
                scrapedByCnr.size(), changes, newCases, missing, waiting, rejected, warnings);
    }

    /** One entry per CNR; anything without a valid CNR can't be matched and is skipped. */
    private static Map<String, ScrapedCase> validAndUnique(List<ScrapedCase> scrapedCases) {
        Map<String, ScrapedCase> byCnr = new LinkedHashMap<>();
        for (ScrapedCase scraped : scrapedCases) {
            if (ValidationUtil.isValidCnr(scraped.cnr())) {
                byCnr.putIfAbsent(scraped.cnr(), scraped);
            } else {
                LOGGER.warn("Skipping a case without a valid CNR: {} {}/{}", scraped.caseType(), scraped.caseNumber(), scraped.caseYear());
            }
        }
        return byCnr;
    }

    /**
     * A case we already know for this lawyer: sanity check, record every changed field in
     * case_history, then update the stored case. The case is shared, so every lawyer on it sees
     * the update, and each of them is told about a new next date (LA-15). Returns the updated case,
     * or null if it was rejected.
     */
    private LegalCase updateKnownCase(LawyerCase link, ScrapedCase scraped, LocalDate today, Instant now,
                                 List<Change> changes, List<Rejected> rejected) {
        LegalCase legalCase = link.getLegalCase();
        link.setMissingSince(null);   // seen again

        List<String> problems = CaseSanityCheck.problems(legalCase, scraped, today);
        if (!problems.isEmpty()) {
            rejected.add(new Rejected(scraped.cnr(), problems));
            return null;   // stored case untouched: it stays due and is checked again
        }
        boolean newNextDate = false;
        for (FieldChange change : CaseChangeDetector.detect(legalCase, scraped)) {
            newNextDate |= change.field() == CaseField.NEXT_HEARING_DATE && change.newValue() != null;
            caseHistoryRepository.save(CaseHistory.builder().legalCase(legalCase).fieldChanged(change.field().name())
                    .oldValue(change.oldValue()).newValue(change.newValue()).detectedAt(now).build());
            changes.add(new Change(legalCase.getCnr(), legalCase.getCaseTitle(), change.field(), change.oldValue(), change.newValue()));
        }
        caseMapper.mapScrapedCaseToLegalCase(scraped, legalCase, now);
        if (newNextDate) {
            notifications.nextDateChanged(legalCase, now);   // after mapping: court and title as eCourts shows them now
        }
        return legalCase;
    }

    /**
     * A CNR this lawyer isn't linked to yet: a newly registered case. Reuse the stored case if
     * another lawyer brought it in, and link it as tracked. Returns the saved case, or null if it
     * was rejected.
     */
    private LegalCase addNewCase(Lawyer lawyer, ScrapedCase scraped, LocalDate today, Instant now,
                            List<CaseRef> newCases, List<Rejected> rejected) {
        LegalCase legalCase = legalCaseRepository.findByCnr(scraped.cnr()).orElseGet(LegalCase::new);
        List<String> problems = CaseSanityCheck.problems(legalCase, scraped, today);
        if (!problems.isEmpty()) {
            rejected.add(new Rejected(scraped.cnr(), problems));
            return null;
        }
        caseMapper.mapScrapedCaseToLegalCase(scraped, legalCase, now);
        legalCase = legalCaseRepository.save(legalCase);
        // The lawyer's courts are their choice (LA-12): a case found here never adds a court
        lawyerCaseRepository.save(LawyerCase.builder().lawyer(lawyer).legalCase(legalCase).addedAt(now).build());
        newCases.add(new CaseRef(legalCase.getCnr(), legalCase.getCaseTitle(), legalCase.getNextHearingDate()));
        return legalCase;
    }

    /**
     * Tracked cases in a searched complex that didn't appear: probably disposed or transferred
     * (confirmed later, LA-36). Marked per lawyer, once. If a complex returned NO cases while the
     * lawyer has tracked cases there, nothing is marked: every case ending at once is far less
     * likely than a wrong bar number or an eCourts glitch, so a human looks first. (A wrong
     * CAPTCHA no longer gets here: the scraper reports it as exit 6, LA-20.)
     */
    private static List<CaseRef> markMissing(RefreshPlan plan, Map<String, LawyerCase> linksByCnr,
                                             Map<String, ScrapedCase> scrapedByCnr, Instant now, List<String> warnings) {
        Set<String> complexesWithResults = new HashSet<>();
        scrapedByCnr.values().forEach(scraped -> complexesWithResults.add(scraped.courtComplexCode()));

        List<CaseRef> missing = new ArrayList<>();
        for (String complex : plan.complexesToSearch()) {
            List<LawyerCase> trackedHere = linksByCnr.values().stream()
                    .filter(link -> Boolean.TRUE.equals(link.getTracked()))
                    .filter(link -> complex.equals(link.getLegalCase().getCourtComplexCode()))
                    .toList();
            if (!complexesWithResults.contains(complex)) {
                if (!trackedHere.isEmpty()) {
                    warnings.add("complex " + complex + " returned no cases although " + trackedHere.size()
                            + " tracked case(s) are there; eCourts said 'Record not found'. Nothing marked missing; please check.");
                }
                continue;
            }
            for (LawyerCase link : trackedHere) {
                LegalCase legalCase = link.getLegalCase();
                if (!scrapedByCnr.containsKey(legalCase.getCnr())) {
                    if (link.getMissingSince() == null) {
                        link.setMissingSince(now);
                    }
                    missing.add(new CaseRef(legalCase.getCnr(), legalCase.getCaseTitle(), legalCase.getNextHearingDate()));
                }
            }
        }
        return missing;
    }

    /**
     * Due cases that were searched but still show a date on or before today: eCourts hasn't been
     * updated yet. They stay due for tomorrow. Stale after a few days: a human should look.
     */
    private static List<Waiting> stillWaiting(RefreshPlan plan, Map<String, LawyerCase> linksByCnr, LocalDate today) {
        List<Waiting> waiting = new ArrayList<>();
        for (RefreshPlan.DueCase due : plan.dueCases()) {
            LawyerCase link = linksByCnr.get(due.cnr());
            if (link == null || link.getMissingSince() != null) {
                continue;   // reported as missing instead
            }
            LegalCase legalCase = link.getLegalCase();
            LocalDate next = legalCase.getNextHearingDate();
            if (next != null && !next.isAfter(today)) {
                long days = ChronoUnit.DAYS.between(next, today);
                waiting.add(new Waiting(legalCase.getCnr(), legalCase.getCaseTitle(), next, days,
                        days >= RefreshConstants.STALE_AFTER_DAYS));
            }
        }
        return waiting;
    }

    /** Every search lists all the lawyer's cases there, so it also counts as new-case discovery. */
    private void recordSearches(Lawyer lawyer, List<String> complexes, Instant now) {
        for (String complex : complexes) {
            LawyerComplexSearch search = complexSearchRepository.findByLawyerIdAndCourtComplexCode(lawyer.getId(), complex)
                    .orElseGet(() -> LawyerComplexSearch.builder().lawyer(lawyer).courtComplexCode(complex).build());
            search.setLastSearchedAt(now);
            complexSearchRepository.save(search);
        }
    }

    /** Last refreshed time and the new total, written directly; the lawyer may have been deleted meanwhile. */
    private void updateLawyer(UUID lawyerId, List<CaseRef> newCases, Instant now) {
        if (lawyerRepository.recordRefresh(lawyerId, now, newCases.size()) == 0) {
            throw new LawyerNotFoundException(lawyerId);   // rolls the whole refresh back
        }
    }
}

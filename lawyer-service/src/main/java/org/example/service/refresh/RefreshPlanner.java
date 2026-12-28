package org.example.service.refresh;

import org.example.constants.CaseConstants;
import org.example.constants.RefreshConstants;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LegalCase;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LawyerDueSummary;
import org.example.domain.repository.LawyerRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Decides which cases are due and what a refresh should search (LA-9), and what the weekly
 * discovery searches (LA-12). Reads only; scraping and saving changes is LA-10, the runs LA-11.
 */
@Service
public class RefreshPlanner {

    private final LawyerRepository lawyerRepository;
    private final LawyerCaseRepository lawyerCaseRepository;
    private final Clock clock;

    public RefreshPlanner(LawyerRepository lawyerRepository, LawyerCaseRepository lawyerCaseRepository, Clock clock) {
        this.lawyerRepository = lawyerRepository;
        this.lawyerCaseRepository = lawyerCaseRepository;
        this.clock = clock;
    }

    /** Every lawyer with something due tonight (hearing today or earlier), most overdue first. One grouped SQL query. */
    public List<LawyerDueSummary> lawyersWithDueCases() {
        return lawyersWithDueCases(today());
    }

    /** Every lawyer with a case due by {@code dueBy}: today for the night run, yesterday for the morning catch-up. */
    public List<LawyerDueSummary> lawyersWithDueCases(LocalDate dueBy) {
        return lawyerCaseRepository.findLawyersWithDueCases(dueBy, checkedBefore(), CaseConstants.CLOSED_STATUSES);
    }

    /** Every active lawyer, oldest first: the Sunday discovery run searches them all. */
    public List<UUID> lawyersForDiscovery() {
        return lawyerRepository.findActiveIds();
    }

    /**
     * One lawyer's discovery plan: search {@code courtComplexCodes} (null = all the lawyer's
     * courts) even with nothing due, so new cases there are found.
     */
    public RefreshPlan discoveryPlanFor(UUID lawyerId, List<String> courtComplexCodes) {
        Lawyer lawyer = lawyerRepository.findById(lawyerId).orElseThrow(() -> new LawyerNotFoundException(lawyerId));
        Map<Boolean, List<LegalCase>> byTracked = trackedAndUntracked(lawyerId);
        return discoveryPlan(lawyer, byTracked.get(true), byTracked.get(false), today(), courtComplexCodes, checkedBefore());
    }

    /** One lawyer's plan for tonight. */
    public RefreshPlan planFor(UUID lawyerId) {
        return planFor(lawyerId, today());
    }

    /** One lawyer's plan for a run whose cases are due by {@code dueBy}. Loads that lawyer's links (one query). */
    public RefreshPlan planFor(UUID lawyerId, LocalDate dueBy) {
        Lawyer lawyer = lawyerRepository.findById(lawyerId).orElseThrow(() -> new LawyerNotFoundException(lawyerId));
        Map<Boolean, List<LegalCase>> byTracked = trackedAndUntracked(lawyerId);
        return plan(lawyer, byTracked.get(true), byTracked.get(false), today(), dueBy, checkedBefore());
    }

    /** The lawyer's cases (one query), split into tracked (true) and untracked (false). */
    private Map<Boolean, List<LegalCase>> trackedAndUntracked(UUID lawyerId) {
        return lawyerCaseRepository.findAllWithCase(lawyerId).stream()
                .collect(Collectors.partitioningBy(link -> Boolean.TRUE.equals(link.getTracked()),
                        Collectors.mapping(LawyerCase::getLegalCase, Collectors.toList())));
    }

    /**
     * The due rule. A hearing on or before {@code dueBy} has happened (or should have), so eCourts
     * may now show a new date. "On or before", not "on": if eCourts isn't updated tonight, the case
     * stays due tomorrow instead of being forgotten.
     * A case without a next date is not due daily (it would cost a CAPTCHA every evening);
     * the Sunday discovery run lists it (LA-12).
     */
    static boolean isDue(LegalCase legalCase, LocalDate dueBy) {
        return legalCase.getNextHearingDate() != null
                && !legalCase.getNextHearingDate().isAfter(dueBy)
                // null-safe: Set.of(...).contains(null) throws, and a missing status means "keep checking"
                && (legalCase.getCaseStatus() == null || !CaseConstants.CLOSED_STATUSES.contains(legalCase.getCaseStatus()));
    }

    /** Its detail page was read after {@code checkedBefore} (e.g. by another lawyer's job on the same case). */
    static boolean recentlyChecked(LegalCase legalCase, Instant checkedBefore) {
        return legalCase.getLastCheckedAt() != null && !legalCase.getLastCheckedAt().isBefore(checkedBefore);
    }

    /**
     * Pure function of its inputs: what unit tests exercise. Each step is its own method;
     * every later step builds on the due cases from the first.
     *
     * @param untrackedCases cases the lawyer stopped tracking: never due, never opened
     */
    static RefreshPlan plan(Lawyer lawyer, List<LegalCase> trackedCases, List<LegalCase> untrackedCases,
                            LocalDate today, LocalDate dueBy, Instant checkedBefore) {
        List<LegalCase> due = dueCases(trackedCases, dueBy, checkedBefore);
        Set<String> complexes = complexesToSearch(due, lawyer);
        return build(lawyer, trackedCases, untrackedCases, today, due, complexes);
    }

    /**
     * Discovery (LA-12), pure: search the given courts whatever is due. Every known case there is
     * only listed, so the detail pages opened are the NEW cases, plus cases due tonight in those
     * courts: their pages cost no extra CAPTCHA, the search happens anyway.
     *
     * @param courtComplexCodes the courts to search; null = all the lawyer's courts
     */
    static RefreshPlan discoveryPlan(Lawyer lawyer, List<LegalCase> trackedCases, List<LegalCase> untrackedCases,
                                     LocalDate today, List<String> courtComplexCodes, Instant checkedBefore) {
        List<String> requested = courtComplexCodes != null ? courtComplexCodes
                : lawyer.getCourtComplexCodes() != null ? lawyer.getCourtComplexCodes() : List.of();
        Set<String> complexes = new TreeSet<>(requested);
        List<LegalCase> due = dueCases(trackedCases, today, checkedBefore).stream()
                .filter(legalCase -> complexes.contains(legalCase.getCourtComplexCode()))
                .toList();
        return build(lawyer, trackedCases, untrackedCases, today, due, complexes);
    }

    /** Steps 3 and 4, shared by both plans: what to list without opening, and the priority. */
    private static RefreshPlan build(Lawyer lawyer, List<LegalCase> trackedCases, List<LegalCase> untrackedCases,
                                     LocalDate today, List<LegalCase> due, Set<String> complexes) {
        List<LegalCase> known = new ArrayList<>(trackedCases);
        known.addAll(untrackedCases);
        Set<String> skip = skipDetails(known, due, complexes);

        return new RefreshPlan(lawyer.getId(), lawyer.getName(), lawyer.getBarNumber(),
                lawyer.getStateCode(), lawyer.getDistrict(), today,
                due.stream().map(RefreshPlanner::toDueCase).toList(),
                List.copyOf(complexes), List.copyOf(skip), oldestDueDate(due));
    }

    /** Step 1: the cases whose hearing day has arrived and that nobody read just now, most overdue first. */
    static List<LegalCase> dueCases(List<LegalCase> trackedCases, LocalDate dueBy, Instant checkedBefore) {
        return trackedCases.stream()
                .filter(legalCase -> isDue(legalCase, dueBy))
                .filter(legalCase -> !recentlyChecked(legalCase, checkedBefore))
                .sorted(Comparator.comparing(LegalCase::getNextHearingDate).thenComparing(LegalCase::getCnr))
                .toList();
    }

    /** Step 2: only the complexes that have a due case; each one costs a CAPTCHA. */
    static Set<String> complexesToSearch(List<LegalCase> due, Lawyer lawyer) {
        Set<String> complexes = new TreeSet<>();
        for (LegalCase legalCase : due) {
            if (legalCase.getCourtComplexCode() != null) {
                complexes.add(legalCase.getCourtComplexCode());
            } else if (lawyer.getCourtComplexCodes() != null) {
                // Complex unknown (shouldn't happen after V2): search all of the lawyer's complexes rather than miss it
                complexes.addAll(lawyer.getCourtComplexCodes());
            }
        }
        return complexes;
    }

    /**
     * Step 3: what the scraper may list without opening. Known (tracked or not), not due, and in a
     * complex we search anyway. A skip list (not an "only these" list) so that NEW cases, which we can't
     * name in advance, are always opened. A case with an unknown complex could show up in any
     * search, so it's skipped too.
     */
    static Set<String> skipDetails(List<LegalCase> knownCases, List<LegalCase> due, Set<String> complexes) {
        Set<String> dueCnrs = due.stream().map(LegalCase::getCnr).collect(Collectors.toSet());
        Set<String> skip = new TreeSet<>();
        for (LegalCase legalCase : knownCases) {
            boolean inSearchedComplex = legalCase.getCourtComplexCode() == null
                    || complexes.contains(legalCase.getCourtComplexCode());
            if (!dueCnrs.contains(legalCase.getCnr()) && inSearchedComplex) {
                skip.add(legalCase.getCnr());
            }
        }
        return skip;
    }

    /** Step 4: the queue's priority, the most overdue hearing; null when nothing is due. */
    static LocalDate oldestDueDate(List<LegalCase> due) {
        return due.stream().map(LegalCase::getNextHearingDate).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
    }

    private static RefreshPlan.DueCase toDueCase(LegalCase legalCase) {
        return new RefreshPlan.DueCase(legalCase.getCnr(), legalCase.getCaseTitle(),
                legalCase.getNextHearingDate(), legalCase.getCourtComplexCode());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private Instant checkedBefore() {
        return Instant.now(clock).minus(RefreshConstants.RECHECK_AFTER);
    }
}

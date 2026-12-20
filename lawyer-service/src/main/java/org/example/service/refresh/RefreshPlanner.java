package org.example.service.refresh;

import org.example.constants.CaseConstants;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LegalCase;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LawyerDueSummary;
import org.example.domain.repository.LawyerRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Decides which cases are due and what the evening refresh should search (LA-9).
 * Reads only; scraping and saving changes is LA-10, queueing LA-11.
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

    /** Every lawyer with something due today, most overdue first. One grouped SQL query. */
    public List<LawyerDueSummary> lawyersWithDueCases() {
        return lawyerCaseRepository.findLawyersWithDueCases(today(), CaseConstants.CLOSED_STATUSES);
    }

    /** One lawyer's plan for tonight. Loads only that lawyer's tracked cases (one query). */
    public RefreshPlan planFor(UUID lawyerId) {
        Lawyer lawyer = lawyerRepository.findById(lawyerId).orElseThrow(() -> new LawyerNotFoundException(lawyerId));
        List<LegalCase> tracked = lawyerCaseRepository.findTrackedWithCase(lawyerId).stream()
                .map(LawyerCase::getLegalCase)
                .toList();
        return plan(lawyer, tracked, today());
    }

    /**
     * The due rule. A hearing on or before today has happened (or should have), so eCourts may
     * now show a new date. "On or before", not "on": if eCourts isn't updated tonight, the case
     * stays due tomorrow instead of being forgotten.
     * A case without a next date is not due daily (it would cost a CAPTCHA every evening);
     * the weekly discovery run sees it.
     */
    static boolean isDue(LegalCase legalCase, LocalDate today) {
        return legalCase.getNextHearingDate() != null
                && !legalCase.getNextHearingDate().isAfter(today)
                // null-safe: Set.of(...).contains(null) throws, and a missing status means "keep checking"
                && (legalCase.getCaseStatus() == null || !CaseConstants.CLOSED_STATUSES.contains(legalCase.getCaseStatus()));
    }

    /**
     * Pure function of its inputs: what unit tests exercise. Each step is its own method;
     * every later step builds on the due cases from the first.
     */
    static RefreshPlan plan(Lawyer lawyer, List<LegalCase> trackedCases, LocalDate today) {
        List<LegalCase> due = dueCases(trackedCases, today);
        Set<String> complexes = complexesToSearch(due, lawyer);
        Set<String> skip = skipDetails(trackedCases, due, complexes);

        return new RefreshPlan(lawyer.getId(), lawyer.getName(), lawyer.getBarNumber(),
                lawyer.getStateCode(), lawyer.getDistrict(), today,
                due.stream().map(RefreshPlanner::toDueCase).toList(),
                List.copyOf(complexes), List.copyOf(skip), oldestDueDate(due));
    }

    /** Step 1: the cases whose hearing day has arrived, most overdue first. */
    static List<LegalCase> dueCases(List<LegalCase> trackedCases, LocalDate today) {
        return trackedCases.stream()
                .filter(legalCase -> isDue(legalCase, today))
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
     * Step 3: what the scraper may list without opening. Known, not due, and in a complex we
     * search anyway. A skip list (not an "only these" list) so that NEW cases, which we can't
     * name in advance, are always opened. A case with an unknown complex could show up in any
     * search, so it's skipped too.
     */
    static Set<String> skipDetails(List<LegalCase> trackedCases, List<LegalCase> due, Set<String> complexes) {
        Set<String> dueCnrs = due.stream().map(LegalCase::getCnr).collect(Collectors.toSet());
        Set<String> skip = new TreeSet<>();
        for (LegalCase legalCase : trackedCases) {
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
}

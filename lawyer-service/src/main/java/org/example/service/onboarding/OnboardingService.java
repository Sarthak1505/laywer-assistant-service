package org.example.service.onboarding;

import org.example.constants.CourtComplexes;

import org.example.config.AppProperties;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LawyerComplexSearch;
import org.example.domain.entity.LegalCase;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LawyerComplexSearchRepository;
import org.example.domain.repository.LawyerRepository;
import org.example.domain.repository.LegalCaseRepository;
import org.example.service.jobs.UncheckedCaseResolver;
import org.example.service.notifications.NotificationService;
import org.example.service.onboarding.OnboardingResult.CaseSummary;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * F01: onboard a lawyer by bar number. Used today by POST /v1/admin/lawyers; later by the
 * WhatsApp bot after its onboarding conversation.
 */
@Service
public class OnboardingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OnboardingService.class);

    private final LawyerRepository lawyerRepository;
    private final LegalCaseRepository legalCaseRepository;
    private final LawyerCaseRepository lawyerCaseRepository;
    private final LawyerComplexSearchRepository complexSearchRepository;
    private final ScraperClient scraper;
    private final CaseMapper caseMapper;
    private final UncheckedCaseResolver uncheckedResolver;
    private final NotificationService notifications;
    private final AppProperties.Coverage coverage;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public OnboardingService(LawyerRepository lawyerRepository, LegalCaseRepository legalCaseRepository, LawyerCaseRepository lawyerCaseRepository,
                             LawyerComplexSearchRepository complexSearchRepository, ScraperClient scraper, CaseMapper caseMapper, UncheckedCaseResolver uncheckedResolver,
                             NotificationService notifications, AppProperties properties,
                             PlatformTransactionManager transactionManager, Clock clock) {
        this.lawyerRepository = lawyerRepository;
        this.legalCaseRepository = legalCaseRepository;
        this.lawyerCaseRepository = lawyerCaseRepository;
        this.complexSearchRepository = complexSearchRepository;
        this.scraper = scraper;
        this.caseMapper = caseMapper;
        this.uncheckedResolver = uncheckedResolver;
        this.notifications = notifications;
        this.coverage = properties.coverage();
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public OnboardingResult onboard(OnboardingRequest request) {
        String barNumber = request.barNumber().trim().toUpperCase(Locale.ROOT);
        if (lawyerRepository.existsByBarNumber(barNumber)) {
            throw new DuplicateLawyerException(barNumber);   // checked before spending any CAPTCHA
        }
        List<String> complexes = request.courtComplexCodes() == null || request.courtComplexCodes().isEmpty()
                ? CourtComplexes.CODE_BY_NAME.values().stream().sorted().toList()
                : request.courtComplexCodes();

        // 1. Scrape first, with NO database transaction open: this takes minutes (one CAPTCHA per
        //    complex, all in one browser session). If any complex fails, nothing at all is saved.
        List<ScrapedCase> scraped = scraper.scrapeByBarNumber(coverage.state(), coverage.district(), complexes, barNumber);

        // Group by the complex each case was found in; complexes with no cases keep an empty list
        Map<String, List<ScrapedCase>> casesByComplex = new LinkedHashMap<>();
        complexes.forEach(code -> casesByComplex.put(code, new ArrayList<>()));
        for (ScrapedCase scrapedCase : scraped) {
            casesByComplex.computeIfAbsent(scrapedCase.courtComplexCode(), code -> new ArrayList<>()).add(scrapedCase);
        }

        // 2. Save everything in one short transaction: either the lawyer with all their cases, or nothing.
        return transactions.execute(status -> save(request, barNumber, casesByComplex));
    }

    private OnboardingResult save(OnboardingRequest request, String barNumber,
                                  Map<String, List<ScrapedCase>> casesByComplex) {
        Instant now = Instant.now(clock);   // an exact moment, stored in UTC; the same on any server

        Lawyer lawyer = lawyerRepository.save(Lawyer.builder()
                .name(request.name().trim())
                .barNumber(barNumber)
                .stateCode(coverage.state())
                .district(coverage.district())
                .courtComplexCodes(trackedCourts(request, casesByComplex))
                .whatsappNumber(request.whatsappNumber().trim())
                .onboardedAt(now)
                .lastRefreshedAt(now)
                .updatedAt(now)
                .build());

        // One entry per CNR (a CNR belongs to one court, but never store it twice)
        Map<String, ScrapedCase> byCnr = new LinkedHashMap<>();
        casesByComplex.values().forEach(list -> list.forEach(scraped -> {
            if (ValidationUtil.isValidCnr(scraped.cnr())) {
                byCnr.putIfAbsent(scraped.cnr(), scraped);
            } else {
                LOGGER.warn("Skipping a case without a valid CNR: {} {}/{}", scraped.caseType(), scraped.caseNumber(), scraped.caseYear());
            }
        }));

        List<CaseSummary> summaries = new ArrayList<>();
        List<LegalCase> readCases = new ArrayList<>();
        for (ScrapedCase scraped : byCnr.values()) {
            // A case is stored once: if another lawyer on the same case was onboarded first, reuse it
            LegalCase legalCase = legalCaseRepository.findByCnr(scraped.cnr()).orElseGet(LegalCase::new);
            caseMapper.mapScrapedCaseToLegalCase(scraped, legalCase, now);
            legalCase = legalCaseRepository.save(legalCase);
            if (scraped.detailsFetched()) {
                readCases.add(legalCase);
            }

            if (!lawyerCaseRepository.existsByLawyerIdAndLegalCaseId(lawyer.getId(), legalCase.getId())) {
                lawyerCaseRepository.save(LawyerCase.builder().lawyer(lawyer).legalCase(legalCase).addedAt(now).build());
            }
            summaries.add(new CaseSummary(legalCase.getCnr(), legalCase.getCaseTitle(),
                    legalCase.getNextHearingDate(), legalCase.getCourtName()));
        }

        // A shared case may be on another lawyer's morning report: keep that report true
        uncheckedResolver.casesRead(readCases, now);
        recordSearches(lawyer, casesByComplex.keySet(), now);
        lawyer.setTotalCasesTracked(summaries.size());   // saved at commit: the entity is managed
        notifications.welcome(lawyer, summaries.size(), now);   // queued with the lawyer: rolled back together
        LOGGER.info("Onboarded {} ({}): {} case(s) in complexes {}",
                lawyer.getName(), barNumber, summaries.size(), lawyer.getCourtComplexCodes());
        return new OnboardingResult(lawyer.getId(), lawyer.getName(), barNumber,
                lawyer.getCourtComplexCodes(), summaries.size(), summaries);
    }

    /**
     * The courts we search for this lawyer from now on (LA-12). The ones they named, if they did:
     * their choice, even where nothing was found yet. Otherwise the ones where cases were found;
     * if none were, all that were searched, so the Sunday discovery still looks there.
     */
    private static List<String> trackedCourts(OnboardingRequest request, Map<String, List<ScrapedCase>> casesByComplex) {
        if (request.courtComplexCodes() != null && !request.courtComplexCodes().isEmpty()) {
            return List.copyOf(new LinkedHashSet<>(request.courtComplexCodes()));
        }
        List<String> complexesWithCases = casesByComplex.entrySet().stream()
                .filter(entry -> !entry.getValue().isEmpty())
                .map(Map.Entry::getKey)
                .toList();
        return complexesWithCases.isEmpty() ? List.copyOf(casesByComplex.keySet()) : complexesWithCases;
    }

    /** Onboarding listed every case in these courts: that counts as a search (lawyer_complex_searches). */
    private void recordSearches(Lawyer lawyer, Collection<String> complexes, Instant now) {
        for (String complex : complexes) {
            complexSearchRepository.save(LawyerComplexSearch.builder().lawyer(lawyer).courtComplexCode(complex)
                    .lastSearchedAt(now).build());
        }
    }
}

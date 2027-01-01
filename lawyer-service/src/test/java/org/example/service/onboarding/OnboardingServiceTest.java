package org.example.service.onboarding;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.config.AppProperties;
import org.example.domain.entity.Lawyer;
import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.LegalCase;
import org.example.domain.repository.LawyerCaseRepository;
import org.example.domain.repository.LawyerComplexSearchRepository;
import org.example.domain.repository.LawyerRepository;
import org.example.domain.repository.LegalCaseRepository;
import org.example.service.jobs.UncheckedCaseResolver;
import org.example.service.notifications.NotificationService;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.example.service.scraper.ScrapedCase;
import org.example.service.scraper.ScraperClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** The onboarding flow with a fake scraper and mocked repositories: no browser, no database. */
class OnboardingServiceTest {

    private static final AppProperties PROPERTIES = new AppProperties(
            new AppProperties.Coverage("Haryana", "Gurugram"),
            new AppProperties.Scraper("python", ".", Duration.ofMinutes(1)),
            new AppProperties.Admin("token"), null);

    /** 12 Dec 2026, 19:30 IST: every timestamp onboarding writes comes from this clock. */
    private static final Instant NOW = Instant.parse("2026-12-12T14:00:00Z");

    private final ObjectMapper objectMapper = Jackson2ObjectMapperBuilder.json().build();
    private final LawyerRepository lawyers = mock(LawyerRepository.class);
    private final LegalCaseRepository cases = mock(LegalCaseRepository.class);
    private final LawyerCaseRepository links = mock(LawyerCaseRepository.class);
    private final List<List<String>> scraperCalls = new ArrayList<>();

    /** Sohna (1140025) has two cases; the other two complexes have none. */
    private Map<String, List<ScrapedCase>> casesByComplex = Map.of(
            "1140025", List.of(scraped("HRGRA00004132026", "2026-12-04", "1140025"),
                               scraped("HRGRA10015552025", "2026-12-23", "1140025")));

    /** Like the real scraper: ONE call for all complexes, every case tagged with its complex. */
    private final ScraperClient fakeScraper = (state, district, complexes, bar, skip) -> {
        scraperCalls.add(complexes);
        return complexes.stream().flatMap(code -> casesByComplex.getOrDefault(code, List.of()).stream()).toList();
    };

    private OnboardingService service(ScraperClient scraper) {
        return new OnboardingService(lawyers, cases, links, mock(LawyerComplexSearchRepository.class), scraper,
                new CaseMapper(objectMapper),
                mock(UncheckedCaseResolver.class), mock(NotificationService.class), PROPERTIES,
                mock(PlatformTransactionManager.class), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static ScrapedCase scraped(String cnr, String nextDate, String courtComplexCode) {
        return new ScrapedCase(cnr, cnr.substring(0, 6), courtComplexCode, "CS", "321", "2026", List.of("A"), List.of("B"),
                "Yashdeep Sharma", "Sohna", "2", "Civil Judge", null, null, null, LocalDate.parse(nextDate),
                "Evidence", "PENDING", 3, 3, true);
    }

    private static OnboardingRequest request() {
        return new OnboardingRequest("Yashdeep Sharma", " ph/2624/2024 ", "9800000000", null);
    }

    @BeforeEach
    void repositoriesBehaveLikeTheDatabase() {
        // save() assigns an id, as the database would
        when(lawyers.save(any(Lawyer.class))).thenAnswer(call -> {
            Lawyer lawyer = call.getArgument(0);
            lawyer.setId(UUID.randomUUID());
            return lawyer;
        });
        when(cases.save(any(LegalCase.class))).thenAnswer(call -> {
            LegalCase legalCase = call.getArgument(0);
            if (legalCase.getId() == null) legalCase.setId(UUID.randomUUID());
            return legalCase;
        });
        when(cases.findByCnr(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void searchesEveryComplexAndKeepsOnlyThoseWithCases() {
        OnboardingResult result = service(fakeScraper).onboard(request());

        assertThat(scraperCalls).containsExactly(List.of("1140024", "1140025", "1140026"));   // one call, all complexes
        assertThat(result.courtComplexCodes()).containsExactly("1140025");
        assertThat(result.barNumber()).isEqualTo("PH/2624/2024");   // trimmed and upper-cased
        assertThat(result.casesTracked()).isEqualTo(2);
        assertThat(result.cases()).extracting(OnboardingResult.CaseSummary::cnr)
                .containsExactly("HRGRA00004132026", "HRGRA10015552025");
        verify(cases, times(2)).save(any(LegalCase.class));
        verify(links, times(2)).save(any(LawyerCase.class));
    }

    @Test
    void everyTimestampComesFromTheClock() {
        service(fakeScraper).onboard(request());

        ArgumentCaptor<Lawyer> lawyer = ArgumentCaptor.forClass(Lawyer.class);
        verify(lawyers).save(lawyer.capture());
        assertThat(lawyer.getValue().getOnboardedAt()).isEqualTo(NOW);
        ArgumentCaptor<LegalCase> legalCase = ArgumentCaptor.forClass(LegalCase.class);
        verify(cases, times(2)).save(legalCase.capture());
        assertThat(legalCase.getAllValues()).allSatisfy(c -> assertThat(c.getCreatedAt()).isEqualTo(NOW));
        ArgumentCaptor<LawyerCase> link = ArgumentCaptor.forClass(LawyerCase.class);
        verify(links, times(2)).save(link.capture());
        assertThat(link.getAllValues()).allSatisfy(l -> assertThat(l.getAddedAt()).isEqualTo(NOW));
    }

    @Test
    void reusesACaseAnotherLawyerAlreadyBroughtIn() {
        LegalCase alreadyStored = new LegalCase();
        alreadyStored.setId(UUID.randomUUID());
        alreadyStored.setCnr("HRGRA00004132026");
        when(cases.findByCnr("HRGRA00004132026")).thenReturn(Optional.of(alreadyStored));

        service(fakeScraper).onboard(request());

        ArgumentCaptor<LawyerCase> link = ArgumentCaptor.forClass(LawyerCase.class);
        verify(links, times(2)).save(link.capture());
        assertThat(link.getAllValues().get(0).getLegalCase()).isSameAs(alreadyStored);   // no second copy
    }

    @Test
    void lawyerWithNoCasesKeepsAllSearchedComplexes() {
        casesByComplex = Map.of();
        OnboardingResult result = service(fakeScraper).onboard(request());
        assertThat(result.casesTracked()).isZero();
        assertThat(result.courtComplexCodes()).containsExactly("1140024", "1140025", "1140026");
    }

    @Test
    void usesTheComplexesGivenInTheRequest() {
        service(fakeScraper).onboard(new OnboardingRequest("Yashdeep Sharma", "PH/2624/2024", "9800000000",
                List.of("1140025")));
        assertThat(scraperCalls).containsExactly(List.of("1140025"));
    }

    @Test
    void theCourtsTheLawyerNamedAreKeptEvenWhereNothingWasFoundYet() {   // their choice (LA-12)
        OnboardingResult result = service(fakeScraper).onboard(new OnboardingRequest("Yashdeep Sharma", "PH/2624/2024",
                "9800000000", List.of("1140024", "1140025", "1140025")));
        assertThat(result.courtComplexCodes()).containsExactly("1140024", "1140025");   // District Court has no case yet; no duplicate
    }

    @Test
    void duplicateBarNumberFailsBeforeAnyScrape() {
        when(lawyers.existsByBarNumber("PH/2624/2024")).thenReturn(true);

        assertThatThrownBy(() -> service(fakeScraper).onboard(request()))
                .isInstanceOf(DuplicateLawyerException.class);
        assertThat(scraperCalls).isEmpty();   // no CAPTCHA wasted
    }

    @Test
    void aFailedScrapeSavesNothing() {
        ScraperClient failsOnSohna = (state, district, complexes, bar, skip) -> {
            if (complexes.contains("1140025")) throw new ScrapeFailedException(Reason.BLOCKED, "blocked");
            return List.of();
        };

        assertThatThrownBy(() -> service(failsOnSohna).onboard(request()))
                .isInstanceOf(ScrapeFailedException.class);
        verify(lawyers, never()).save(any());
        verify(cases, never()).save(any());
        verify(links, never()).save(any());
    }
}

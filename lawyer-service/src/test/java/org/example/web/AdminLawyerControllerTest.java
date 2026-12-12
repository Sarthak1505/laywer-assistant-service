package org.example.web;

import org.example.config.AppProperties;
import org.example.security.SecurityConfig;
import org.example.service.onboarding.DuplicateLawyerException;
import org.example.service.onboarding.OnboardingResult;
import org.example.service.onboarding.OnboardingService;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP layer with the real security rules (no database, no scraper). */
@WebMvcTest(AdminLawyerController.class)
@Import({SecurityConfig.class, AdminLawyerControllerTest.Properties.class})
@TestPropertySource(properties = "app.admin.token=test-token")
class AdminLawyerControllerTest {

    /** @WebMvcTest loads only web beans; SecurityConfig also needs AppProperties. */
    @TestConfiguration
    @EnableConfigurationProperties(AppProperties.class)
    static class Properties {
    }

    private static final String VALID_BODY = """
            {"name": "Yashdeep Sharma", "barNumber": "PH/2624/2024", "whatsappNumber": "9800000000"}
            """;
    private static final String INVALID_BODY = """
            {"name": "Yashdeep Sharma", "barNumber": "PH-2624", "whatsappNumber": "9800000000"}
            """;

    @Autowired
    MockMvc mvc;

    @MockBean
    OnboardingService onboarding;

    @Test
    void rejectsAMissingToken() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Missing or wrong bearer token in the Authorization header"));
        verify(onboarding, never()).onboard(any());
    }

    @Test
    void a401TellsTheCallerToUseBearer() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer realm=\"lawyer-assistant\""));
    }

    @Test
    void acceptsALowerCaseScheme() throws Exception {
        when(onboarding.onboard(any())).thenReturn(new OnboardingResult(UUID.randomUUID(), "Yashdeep Sharma",
                "PH/2624/2024", List.of("1140025"), 0, List.of()));
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "bearer test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated());
    }

    @Test
    void rejectsTheRightTokenSentAsBasicOrWithoutAScheme() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Basic test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());
        verify(onboarding, never()).onboard(any());
    }

    @Test
    void rejectsAWrongToken() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer guess")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withoutATokenAnInvalidBodyRevealsNothing() throws Exception {
        // Rejected by the security chain before the controller: 401, not a 400 listing the bad field
        mvc.perform(post("/v1/admin/lawyers").contentType(MediaType.APPLICATION_JSON).content(INVALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("barNumber"))));
    }

    @Test
    void withATokenAnInvalidBodyIs400BeforeAnyScrape() throws Exception {
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(INVALID_BODY))
                .andExpect(status().isBadRequest());
        verify(onboarding, never()).onboard(any());
    }

    @Test
    void onboardsAndReturns201() throws Exception {
        UUID id = UUID.randomUUID();
        when(onboarding.onboard(any())).thenReturn(new OnboardingResult(id, "Yashdeep Sharma", "PH/2624/2024",
                List.of("1140025"), 1,
                List.of(new OnboardingResult.CaseSummary("HRGRA00004132026", "A vs B", LocalDate.of(2026, 12, 4), "Sohna"))));

        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.casesTracked").value(1))
                .andExpect(jsonPath("$.cases[0].nextHearingDate").value("2026-12-04"));
    }

    @Test
    void duplicateIs409() throws Exception {
        when(onboarding.onboard(any())).thenThrow(new DuplicateLawyerException("PH/2624/2024"));
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void blockedIs503WithTheReason() throws Exception {
        when(onboarding.onboard(any())).thenThrow(new ScrapeFailedException(Reason.BLOCKED, "blocked by eCourts"));
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer test-token")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reason").value("BLOCKED"))
                .andExpect(jsonPath("$.retryLater").value(false));
    }

    @Test
    void everythingOutsideTheRulesIsDenied() throws Exception {
        // Deny by default: a path with no rule is closed, even for the admin
        mvc.perform(get("/internal/anything").header("Authorization", "Bearer test-token"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/anything"))
                .andExpect(status().isUnauthorized());
    }
}

package org.example.web;

import org.example.config.AppProperties;
import org.example.security.SecurityConfig;
import org.example.service.refresh.LawyerNotFoundException;
import org.example.service.refresh.RefreshResult;
import org.example.service.refresh.RefreshService;
import org.example.service.scraper.ScrapeFailedException;
import org.example.service.scraper.ScrapeFailedException.Reason;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP layer of the refresh endpoint with the real security rules (no database, no scraper). */
@WebMvcTest(AdminRefreshController.class)
@Import({SecurityConfig.class, AdminRefreshControllerTest.Properties.class})
@TestPropertySource(properties = "app.admin.token=test-token")
class AdminRefreshControllerTest {

    @TestConfiguration
    @EnableConfigurationProperties(AppProperties.class)
    static class Properties {
    }

    private static final String BEARER = "Bearer test-token";
    private static final UUID LAWYER = UUID.fromString("5774d574-d3d9-4887-aa5f-29615f5e1729");
    private static final String PATH = "/v1/admin/lawyers/" + LAWYER + "/refresh";

    @Autowired
    MockMvc mvc;

    @MockBean
    RefreshService refreshService;

    @Test
    void needsTheAdminToken() throws Exception {
        mvc.perform(post(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        verifyNoInteractions(refreshService);
    }

    @Test
    void onlyPostRefreshes() throws Exception {   // a GET must never start a browser
        mvc.perform(get(PATH).header("Authorization", BEARER)).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(refreshService);
    }

    @Test
    void returnsWhatTheRefreshFound() throws Exception {
        when(refreshService.refresh(LAWYER)).thenReturn(new RefreshResult(LAWYER, "Yashdeep Sharma",
                Instant.parse("2026-12-24T14:00:00Z"), true, List.of("1140025"), 6,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));

        mvc.perform(post(PATH).header("Authorization", BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.searched").value(true))
                .andExpect(jsonPath("$.searchedComplexes[0]").value("1140025"))
                .andExpect(jsonPath("$.refreshedAt").value("2026-12-24T14:00:00Z"));
    }

    @Test
    void unknownLawyerIs404() throws Exception {
        when(refreshService.refresh(LAWYER)).thenThrow(new LawyerNotFoundException(LAWYER));
        mvc.perform(post(PATH).header("Authorization", BEARER)).andExpect(status().isNotFound());
    }

    @Test
    void aBlockedScrapeIs503WithRetryLaterFalse() throws Exception {
        when(refreshService.refresh(LAWYER)).thenThrow(new ScrapeFailedException(Reason.BLOCKED, "blocked by eCourts"));
        mvc.perform(post(PATH).header("Authorization", BEARER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.reason").value("BLOCKED"));
    }
}

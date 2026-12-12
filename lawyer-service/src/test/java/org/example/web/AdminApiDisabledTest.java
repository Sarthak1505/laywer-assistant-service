package org.example.web;

import org.example.config.AppProperties;
import org.example.security.SecurityConfig;
import org.example.service.onboarding.OnboardingService;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** With no ADMIN_TOKEN configured, the admin API is off, whatever header is sent. */
@WebMvcTest(AdminLawyerController.class)
@Import({SecurityConfig.class, AdminApiDisabledTest.Properties.class})
@TestPropertySource(properties = "app.admin.token=")
class AdminApiDisabledTest {

    @TestConfiguration
    @EnableConfigurationProperties(AppProperties.class)
    static class Properties {
    }

    @Autowired
    MockMvc mvc;

    @MockBean
    OnboardingService onboarding;

    @Test
    void adminApiIsDisabledWithoutAConfiguredToken() throws Exception {
        // An empty header must not match an empty configured token
        mvc.perform(post("/v1/admin/lawyers").header("Authorization", "Bearer ")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Admin API is disabled: set ADMIN_TOKEN to enable it"));
    }
}

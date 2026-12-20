package org.example.web;

import org.example.config.AppProperties;
import org.example.domain.repository.LawyerDueSummary;
import org.example.security.SecurityConfig;
import org.example.service.refresh.LawyerNotFoundException;
import org.example.service.refresh.RefreshPlan;
import org.example.service.refresh.RefreshPlanner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP layer of the due-cases endpoints with the real security rules (no database). */
@WebMvcTest(AdminDueCasesController.class)
@Import({SecurityConfig.class, AdminDueCasesControllerTest.Properties.class})
@TestPropertySource(properties = "app.admin.token=test-token")
class AdminDueCasesControllerTest {

    @TestConfiguration
    @EnableConfigurationProperties(AppProperties.class)
    static class Properties {
    }

    private static final String BEARER = "Bearer test-token";
    private static final UUID LAWYER = UUID.fromString("5774d574-d3d9-4887-aa5f-29615f5e1729");

    @Autowired
    MockMvc mvc;

    @MockBean
    RefreshPlanner planner;

    @Test
    void bothEndpointsNeedTheAdminToken() throws Exception {
        mvc.perform(get("/v1/admin/due-cases")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/admin/lawyers/" + LAWYER + "/due-cases")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/admin/due-cases").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        verifyNoInteractions(planner);
    }

    @Test
    void listsLawyersWithDueCases() throws Exception {
        when(planner.lawyersWithDueCases()).thenReturn(List.of(
                new LawyerDueSummary(LAWYER, "Yashdeep Sharma", 2, LocalDate.of(2026, 12, 23))));

        mvc.perform(get("/v1/admin/due-cases").header("Authorization", BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Yashdeep Sharma"))
                .andExpect(jsonPath("$[0].dueCases").value(2))
                .andExpect(jsonPath("$[0].oldestDueDate").value("2026-12-23"));
    }

    @Test
    void showsOneLawyersPlan() throws Exception {
        when(planner.planFor(LAWYER)).thenReturn(new RefreshPlan(LAWYER, "Yashdeep Sharma", "PH/2624/2024", "Haryana", "Gurugram",
                LocalDate.of(2026, 12, 24),
                List.of(new RefreshPlan.DueCase("HRGRA00005482025", "A vs B", LocalDate.of(2026, 12, 23), "1140025")),
                List.of("1140025"), List.of("HRGRA00004132026"), LocalDate.of(2026, 12, 23)));

        mvc.perform(get("/v1/admin/lawyers/" + LAWYER + "/due-cases").header("Authorization", BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueCases[0].cnr").value("HRGRA00005482025"))
                .andExpect(jsonPath("$.complexesToSearch[0]").value("1140025"))
                .andExpect(jsonPath("$.skipDetails[0]").value("HRGRA00004132026"))
                .andExpect(jsonPath("$.hasDueCases").value(true));
    }

    @Test
    void unknownLawyerIs404() throws Exception {
        when(planner.planFor(LAWYER)).thenThrow(new LawyerNotFoundException(LAWYER));

        mvc.perform(get("/v1/admin/lawyers/" + LAWYER + "/due-cases").header("Authorization", BEARER))
                .andExpect(status().isNotFound());
    }

    @Test
    void anIdThatIsNotAUuidIs400() throws Exception {
        mvc.perform(get("/v1/admin/lawyers/not-a-uuid/due-cases").header("Authorization", BEARER))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(planner);
    }
}

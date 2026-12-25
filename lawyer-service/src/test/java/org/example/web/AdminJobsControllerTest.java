package org.example.web;

import org.example.config.AppProperties;
import org.example.constants.TimeConstants;
import org.example.domain.entity.enums.RunType;
import org.example.security.SecurityConfig;
import org.example.service.jobs.JobStatusService;
import org.example.service.jobs.JobWorker;
import org.example.service.jobs.UncheckedReport;
import org.example.service.jobs.UncheckedReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP layer of the job endpoints with the real security rules (no database, no worker). */
@WebMvcTest(AdminJobsController.class)
@Import({SecurityConfig.class, AdminJobsControllerTest.Config.class})
@TestPropertySource(properties = "app.admin.token=test-token")
class AdminJobsControllerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    @TestConfiguration
    @EnableConfigurationProperties(AppProperties.class)
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(TODAY.atTime(15, 0).atZone(TimeConstants.INDIA).toInstant(), TimeConstants.INDIA);
        }
    }

    private static final String BEARER = "Bearer test-token";

    @Autowired
    MockMvc mvc;

    @MockBean
    JobStatusService jobStatusService;
    @MockBean
    JobWorker worker;
    @MockBean
    UncheckedReportService reportService;

    @Test
    void everyEndpointNeedsTheAdminToken() throws Exception {
        mvc.perform(get("/v1/admin/jobs")).andExpect(status().isUnauthorized());
        mvc.perform(post("/v1/admin/jobs/enqueue").param("run", "NIGHT")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/admin/unchecked")).andExpect(status().isUnauthorized());
        verifyNoInteractions(jobStatusService, worker, reportService);
    }

    @Test
    void enqueueQueuesTheRequestedRun() throws Exception {
        when(worker.enqueueNow(RunType.MORNING)).thenReturn(
                new JobWorker.EnqueueResult(RunType.MORNING, TODAY, 2, 2, Instant.parse("2026-12-24T11:00:00Z")));

        mvc.perform(post("/v1/admin/jobs/enqueue").param("run", "MORNING").header("Authorization", BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runType").value("MORNING"))
                .andExpect(jsonPath("$.added").value(2));
    }

    @Test
    void anUnknownRunIs400() throws Exception {
        mvc.perform(post("/v1/admin/jobs/enqueue").param("run", "EVENING").header("Authorization", BEARER))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(worker);
    }

    @Test
    void jobsTakesAnIsoDate() throws Exception {
        when(jobStatusService.jobs(LocalDate.of(2026, 12, 23))).thenReturn(List.of());
        mvc.perform(get("/v1/admin/jobs").param("date", "2026-12-23").header("Authorization", BEARER))
                .andExpect(status().isOk());
        verify(jobStatusService).jobs(LocalDate.of(2026, 12, 23));
    }

    @Test
    void buildingTheReportWithoutADateUsesTodayInIndia() throws Exception {
        when(reportService.report(TODAY)).thenReturn(new UncheckedReport(TODAY, List.of()));

        mvc.perform(post("/v1/admin/unchecked").header("Authorization", BEARER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runDate").value("2026-12-24"));
        verify(reportService).build(eq(TODAY), any(Instant.class));
    }
}

package org.example.web;

import org.example.AbstractIntegrationTest;
import org.example.FixedClockConfig;
import org.example.service.refresh.RefreshPlanner;
import org.example.service.scraper.ScraperClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The courts a lawyer practises in (LA-12): POST/DELETE /v1/admin/lawyers/{id}/courts/{name} on a real PostgreSQL. */
@Import(FixedClockConfig.class)
class LawyerCourtsIT extends AbstractIntegrationTest {

    private static final String PATAUDI = "pataudi";

    @MockBean
    ScraperClient scraper;   // nothing here scrapes: the worker is off in tests
    @Autowired
    RefreshPlanner planner;

    private UUID yashdeep;

    @BeforeEach
    void lawyer() {
        yashdeep = UUID.randomUUID();
        jdbc.update("INSERT INTO lawyers (id, name, bar_number, state_code, district, whatsapp_number, court_complex_codes) "
                + "VALUES (?, 'Yashdeep Sharma', 'PH/2624/2024', 'Haryana', 'Gurugram', '9800000000', ARRAY['1140024','1140025'])", yashdeep);
    }

    private ResultActions add(UUID lawyerId, String court) throws Exception {
        return mvc.perform(post("/v1/admin/lawyers/" + lawyerId + "/courts/" + court).header("Authorization", "Bearer " + ADMIN_TOKEN));
    }

    private String courts() {
        return jdbc.queryForObject("SELECT array_to_string(court_complex_codes, ',') FROM lawyers WHERE id = ?", String.class, yashdeep);
    }

    @Test
    void addingACourtTracksItAndQueuesASearchOfThatCourtOnly() throws Exception {
        add(yashdeep, PATAUDI).andExpect(status().isOk())
                .andExpect(jsonPath("$.courts").value(contains("gurugram", "sohna", "pataudi")))
                .andExpect(jsonPath("$.discoveryQueued").value(true));

        assertThat(courts()).isEqualTo("1140024,1140025,1140026");
        assertThat(jdbc.queryForObject("SELECT run_type || ' ' || array_to_string(court_complex_codes, ',') FROM scrape_jobs "
                + "WHERE lawyer_id = ?", String.class, yashdeep)).isEqualTo("DISCOVERY 1140026");
    }

    @Test
    void addingACourtAlreadyTrackedChangesNothing() throws Exception {
        add(yashdeep, "Sohna").andExpect(status().isOk()).andExpect(jsonPath("$.discoveryQueued").value(false));

        assertThat(courts()).isEqualTo("1140024,1140025");
        assertThat(count("scrape_jobs")).isZero();
    }

    @Test
    void removingACourtStopsDiscoveryThere() throws Exception {
        mvc.perform(delete("/v1/admin/lawyers/" + yashdeep + "/courts/gurugram").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courts").value(contains("sohna")));

        assertThat(courts()).isEqualTo("1140025");
        assertThat(planner.discoveryPlanFor(yashdeep, null).complexesToSearch()).containsExactly("1140025");
    }

    @Test
    void aCourtWeDontCoverIs400AndNamesTheOnesWeDo() throws Exception {
        add(yashdeep, "faridabad").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Unknown court 'faridabad'; we cover: gurugram, pataudi, sohna"));
        add(yashdeep, "1140026").andExpect(status().isBadRequest());   // codes are not names: lawyers never see them
        mvc.perform(delete("/v1/admin/lawyers/" + yashdeep + "/courts/faridabad").header("Authorization", "Bearer " + ADMIN_TOKEN))
                .andExpect(status().isBadRequest());
        assertThat(courts()).isEqualTo("1140024,1140025");
    }

    @Test
    void unknownLawyerIs404AndNoTokenIs401() throws Exception {
        add(UUID.randomUUID(), PATAUDI).andExpect(status().isNotFound());
        mvc.perform(delete("/v1/admin/lawyers/" + yashdeep + "/courts/gurugram")).andExpect(status().isUnauthorized());
        assertThat(courts()).isEqualTo("1140024,1140025");
    }
}

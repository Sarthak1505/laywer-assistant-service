package org.example.web;

import org.example.AbstractIntegrationTest;
import org.example.constants.TimeConstants;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The due-cases endpoints end to end on a real PostgreSQL (schema from Flyway V1 + V2), with
 * "today" fixed at 24 Dec 2026 so the results never depend on when the test runs.
 * The rows are the boundary table from the LA-9 review doc.
 */
@Import(DueCasesIT.FixedClock.class)
class DueCasesIT extends AbstractIntegrationTest {

    /** Test-only: replaces the real India clock with one stuck at 24 Dec 2026, noon IST. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary   // wins over ClockConfig's clock wherever a Clock is injected
        Clock fixedClock() {
            return Clock.fixed(LocalDate.of(2026, 12, 24).atTime(LocalTime.NOON).atZone(TimeConstants.INDIA).toInstant(),
                    TimeConstants.INDIA);
        }
    }

    private static final String SOHNA = "1140025";
    private static final String DISTRICT_COURT = "1140024";

    private UUID lawyer(String name, String barNumber, boolean active) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO lawyers (id, name, bar_number, state_code, district, whatsapp_number, is_active, court_complex_codes) "
                + "VALUES (?, ?, ?, 'Haryana', 'Gurugram', '9800000000', ?, ARRAY['1140024','1140025'])", id, name, barNumber, active);
        return id;
    }

    private UUID legalCase(String cnr, String nextHearingDate, String status, String complex) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO legal_cases (id, cnr, case_title, case_status, next_hearing_date, court_complex_code) "
                + "VALUES (?, ?, 'A vs B', ?, CAST(? AS DATE), ?)", id, cnr, status, nextHearingDate, complex);
        return id;
    }

    private void link(UUID lawyerId, UUID caseId, boolean tracked) {
        jdbc.update("INSERT INTO lawyer_cases (lawyer_id, case_id, tracked) VALUES (?, ?, ?)", lawyerId, caseId, tracked);
    }

    private org.springframework.test.web.servlet.ResultActions getAsAdmin(String path) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer " + ADMIN_TOKEN));
    }

    @Test
    void findsExactlyTheDueCasesAndBuildsThePlan() throws Exception {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024", true);
        UUID other = lawyer("Rohit Verma", "PH/1111/2019", true);

        link(yashdeep, legalCase("HRGRA00000000001", "2026-12-23", "PENDING", SOHNA), true);           // A yesterday → due
        link(yashdeep, legalCase("HRGRA00000000002", "2026-12-24", "PENDING", SOHNA), true);           // B today → due
        link(yashdeep, legalCase("HRGRA00000000003", "2026-12-25", "PENDING", SOHNA), true);           // C tomorrow → skip
        link(yashdeep, legalCase("HRGRA00000000004", "2026-12-20", "PENDING", SOHNA), false);          // D untracked → ignored
        link(yashdeep, legalCase("HRGRA00000000005", "2026-12-20", "DISPOSED", SOHNA), true);          // E closed → skip
        link(other, legalCase("HRGRA00000000006", "2026-12-20", "PENDING", SOHNA), true);              // F another lawyer's
        link(yashdeep, legalCase("HRGRA00000000007", null, "PENDING", SOHNA), true);                   // G no date → skip
        link(yashdeep, legalCase("HRGR020000000008", "2027-01-18", "PENDING", DISTRICT_COURT), true);  // other complex, not due

        getAsAdmin("/v1/admin/lawyers/" + yashdeep + "/due-cases")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.today").value("2026-12-24"))
                .andExpect(jsonPath("$.dueCases[*].cnr").value(contains("HRGRA00000000001", "HRGRA00000000002")))
                .andExpect(jsonPath("$.complexesToSearch").value(contains(SOHNA)))
                .andExpect(jsonPath("$.skipDetails").value(contains("HRGRA00000000003", "HRGRA00000000005", "HRGRA00000000007")))
                .andExpect(jsonPath("$.oldestDueDate").value("2026-12-23"));
    }

    @Test
    void theSqlQueryAgreesWithThePlanAndPutsTheMostOverdueFirst() throws Exception {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024", true);
        UUID rohit = lawyer("Rohit Verma", "PH/1111/2019", true);
        UUID nothingDue = lawyer("Anita Rao", "PH/2222/2018", true);
        UUID inactive = lawyer("Old Account", "PH/3333/2015", false);

        link(yashdeep, legalCase("HRGRA00000000001", "2026-12-23", "PENDING", SOHNA), true);
        link(yashdeep, legalCase("HRGRA00000000002", "2026-12-24", "PENDING", SOHNA), true);
        link(yashdeep, legalCase("HRGRA00000000005", "2026-12-20", "DISPOSED", SOHNA), true);   // not counted
        link(rohit, legalCase("HRGRA00000000006", "2026-12-10", "UNKNOWN", SOHNA), true);       // unknown status: still checked
        link(nothingDue, legalCase("HRGRA00000000003", "2026-12-25", "PENDING", SOHNA), true);
        link(inactive, legalCase("HRGRA00000000009", "2026-12-01", "PENDING", SOHNA), true);

        getAsAdmin("/v1/admin/due-cases")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].name").value(contains("Rohit Verma", "Yashdeep Sharma")))   // 10 Dec before 23 Dec
                .andExpect(jsonPath("$[0].dueCases").value(1))
                .andExpect(jsonPath("$[1].dueCases").value(2))
                .andExpect(jsonPath("$[1].oldestDueDate").value("2026-12-23"));
    }

    @Test
    void aCaseSharedByTwoLawyersIsDueForBoth() throws Exception {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024", true);
        UUID rohit = lawyer("Rohit Verma", "PH/1111/2019", true);
        UUID shared = legalCase("HRGRA00000000001", "2026-12-23", "PENDING", SOHNA);
        link(yashdeep, shared, true);
        link(rohit, shared, true);

        getAsAdmin("/v1/admin/due-cases").andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void noDueCasesIsAnEmptyListAndAnEmptyPlan() throws Exception {
        UUID yashdeep = lawyer("Yashdeep Sharma", "PH/2624/2024", true);
        link(yashdeep, legalCase("HRGRA00000000003", "2027-01-15", "PENDING", SOHNA), true);

        getAsAdmin("/v1/admin/due-cases").andExpect(status().isOk()).andExpect(jsonPath("$", empty()));
        getAsAdmin("/v1/admin/lawyers/" + yashdeep + "/due-cases")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasDueCases").value(false))
                .andExpect(jsonPath("$.complexesToSearch", empty()));
    }

    @Test
    void unknownLawyerIs404() throws Exception {
        getAsAdmin("/v1/admin/lawyers/" + UUID.randomUUID() + "/due-cases").andExpect(status().isNotFound());
    }

    @Test
    void needsTheAdminToken() throws Exception {
        mvc.perform(get("/v1/admin/due-cases")).andExpect(status().isUnauthorized());
    }
}

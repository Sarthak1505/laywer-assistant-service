package org.example.service.refresh;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What tonight's refresh should do for one lawyer, without doing it (LA-10 runs it).
 *
 * @param complexesToSearch only the complexes that have a due case: one CAPTCHA each
 * @param skipDetails       the lawyer's other tracked cases in those complexes, known and not due:
 *                          listed by the search but their detail pages are not opened
 * @param oldestDueDate     priority for the queue: most overdue first; null when nothing is due
 */
public record RefreshPlan(UUID lawyerId,
                          String lawyerName,
                          String barNumber,
                          String state,
                          String district,
                          LocalDate today,
                          List<DueCase> dueCases,
                          List<String> complexesToSearch,
                          List<String> skipDetails,
                          LocalDate oldestDueDate) {

    public record DueCase(String cnr, String title, LocalDate nextHearingDate, String courtComplexCode) {
    }

    @JsonProperty("hasDueCases")   // a method, not a record component: Jackson writes it only when asked
    public boolean hasDueCases() {   // true = tonight's refresh has work for this lawyer
        return !dueCases.isEmpty();
    }
}

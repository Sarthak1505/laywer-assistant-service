package org.example.service.jobs;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One morning's "we don't have the new date" list, one entry per lawyer with the cases grouped by
 * reason: what LA-15 turns into one WhatsApp message per lawyer.
 */
public record UncheckedReport(LocalDate runDate, List<LawyerEntry> lawyers) {

    public record LawyerEntry(UUID lawyerId, String lawyerName,
                              List<CaseLine> ecourtsUnavailable,   // "eCourts was unavailable"
                              List<CaseLine> notPublished,         // "eCourts hasn't published the next date yet"
                              List<CaseLine> notFetched) {         // "we couldn't fetch the latest dates"
    }

    public record CaseLine(String cnr, String title, LocalDate hearingDate) {
    }
}

package org.example.service.notifications;

import org.example.constants.NotificationConstants;
import org.example.domain.entity.LegalCase;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * How cases, courts and dates are written inside a message. Pure. Every value is cleaned for
 * WhatsApp's rule on template variables: no line breaks, no tabs, no more than 4 spaces in a row.
 */
public final class MessageText {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private MessageText() {
    }

    /** Any whitespace run (line breaks, tabs, many spaces) becomes one space. */
    public static String variable(String text) {
        return text == null ? "" : text.trim().replaceAll("\\s+", " ");
    }

    /** "13 Jan 2027". */
    public static String date(LocalDate date) {
        return DATE.format(date);
    }

    /** "CS/1234/2025 Sharma vs Gupta": how lawyers name a case. The CNR if we know nothing else. */
    public static String caseLabel(LegalCase legalCase) {
        String number = Stream.of(legalCase.getCaseType(), legalCase.getCaseNumber(), legalCase.getCaseYear())
                .filter(part -> part != null && !part.isBlank())
                .map(String::trim)
                .collect(Collectors.joining("/"));
        String label = Stream.of(number, legalCase.getCaseTitle())
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining(" "));
        return variable(label.isBlank() ? legalCase.getCnr() : label);
    }

    /** The court as eCourts names it ("Civil Judge, Sohna"); a date change always comes from the detail page, which has it. */
    public static String court(LegalCase legalCase) {
        return variable(legalCase.getCourtName());
    }

    /** "CS/1/2026 A vs B (hearing 23 Dec)": one case in the morning list. */
    public static String uncheckedLine(LegalCase legalCase, LocalDate hearingDate) {
        return caseLabel(legalCase) + " (hearing " + SHORT_DATE.format(hearingDate) + ")";
    }

    /**
     * Cases joined with "; " (one variable can't hold a line per case). Stops before
     * MAX_LIST_CHARS and ends with "and N more", so the message stays within WhatsApp's limit.
     */
    public static String list(List<String> items) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            String item = variable(items.get(i));
            String separator = i == 0 ? "" : "; ";
            if (i > 0 && text.length() + separator.length() + item.length() > NotificationConstants.MAX_LIST_CHARS) {
                return text.append("; and ").append(items.size() - i).append(" more").toString();
            }
            text.append(separator).append(item);
        }
        return text.toString();
    }
}

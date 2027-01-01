package org.example.domain.entity.enums;

import java.util.List;

/**
 * The messages we send first, so each must be an approved WhatsApp template (LA-23): fixed text,
 * only the {{n}} variables change. Changing a body here means submitting the template again.
 * The name is what Meta knows the template by; Utility category.
 */
public enum MessageTemplate {

    WELCOME_LAWYER("welcome_lawyer", 2, """
            *Welcome, {{1}}*

            We are now tracking your {{2}} cases on eCourts.

            We will message you here when a next date changes.

            If we could not check a date, we will tell you at 9:30 AM."""),

    NEXT_DATE_CHANGED("next_date_changed", 3, """
            *Next date updated*

            Case: {{1}}

            Court: {{2}}

            Next date: {{3}}

            We will message you when the court gives a new date."""),

    UNCHECKED_ECOURTS_UNAVAILABLE("unchecked_ecourts_unavailable", 1, """
            *Next date not available*

            eCourts was unavailable, so we could not get the next date for:

            {{1}}

            Please check on eCourts or at the court."""),

    UNCHECKED_NOT_PUBLISHED("unchecked_not_published", 1, """
            *Next date not published yet*

            eCourts has not published the next date for:

            {{1}}

            We will keep checking and message you when it appears."""),

    UNCHECKED_NOT_FETCHED("unchecked_not_fetched", 1, """
            *Could not get the next date*

            We could not fetch the latest next date for:

            {{1}}

            Please check on eCourts. We are looking into it.""");

    private final String templateName;
    private final int variableCount;
    private final String body;

    MessageTemplate(String templateName, int variableCount, String body) {
        this.templateName = templateName;
        this.variableCount = variableCount;
        this.body = body;
    }

    public String templateName() {
        return templateName;
    }

    /** The text the lawyer reads: the body with {{1}}, {{2}}, ... filled in order. */
    public String render(List<String> variables) {
        if (variables.size() != variableCount) {
            throw new IllegalArgumentException(name() + " takes " + variableCount + " variable(s), got " + variables.size());
        }
        String text = body;
        for (int i = 0; i < variables.size(); i++) {
            text = text.replace("{{" + (i + 1) + "}}", variables.get(i));
        }
        return text;
    }
}

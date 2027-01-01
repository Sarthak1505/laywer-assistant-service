package org.example.service.notifications;

import org.example.domain.entity.LegalCase;
import org.example.domain.entity.enums.MessageTemplate;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessageTextTest {

    private static LegalCase legalCase(String type, String number, String year, String title) {
        return LegalCase.builder().cnr("HRGRA00005482025").caseType(type).caseNumber(number).caseYear(year)
                .caseTitle(title).courtName("Civil Judge, Sohna").build();
    }

    @Test
    void aCaseIsNamedTheWayLawyersNameIt() {
        assertThat(MessageText.caseLabel(legalCase("CS", "1234", "2025", "Sharma vs Gupta")))
                .isEqualTo("CS/1234/2025 Sharma vs Gupta");
        assertThat(MessageText.caseLabel(legalCase(null, null, null, null))).isEqualTo("HRGRA00005482025");
    }

    @Test
    void variablesNeverHoldLineBreaksTabsOrLongSpaces() {
        // WhatsApp rejects a template variable with \n, \t or more than 4 spaces in a row
        assertThat(MessageText.variable("  Sharma\n vs\tGupta      Ltd ")).isEqualTo("Sharma vs Gupta Ltd");
        assertThat(MessageText.caseLabel(legalCase("CS", "1", "2026", "A\nvs B"))).isEqualTo("CS/1/2026 A vs B");
    }

    @Test
    void datesAreWrittenOut() {
        assertThat(MessageText.date(LocalDate.of(2027, 1, 13))).isEqualTo("13 Jan 2027");
        assertThat(MessageText.uncheckedLine(legalCase("CS", "1", "2026", "A vs B"), LocalDate.of(2026, 12, 23)))
                .isEqualTo("CS/1/2026 A vs B (hearing 23 Dec)");
    }

    @Test
    void aLongListStopsWithHowManyMore() {
        assertThat(MessageText.list(List.of("one", "two"))).isEqualTo("one; two");

        String item = "CS/1234/2025 Sharma vs Gupta (hearing 23 Dec)";   // 45 characters
        String text = MessageText.list(Collections.nCopies(40, item));
        assertThat(text).hasSizeLessThanOrEqualTo(700 + "; and 26 more".length()).endsWith("; and 26 more");
        // the longest message still fits WhatsApp's 1,024 characters
        assertThat(MessageTemplate.UNCHECKED_ECOURTS_UNAVAILABLE.render(List.of(text)).length()).isLessThan(1024);
    }

    @Test
    void aTemplateFillsItsVariablesInOrder() {
        assertThat(MessageTemplate.NEXT_DATE_CHANGED.render(List.of("CS/1/2026 A vs B", "Civil Judge, Sohna", "13 Jan 2027")))
                .isEqualTo("""
                        *Next date updated*

                        Case: CS/1/2026 A vs B

                        Court: Civil Judge, Sohna

                        Next date: 13 Jan 2027

                        We will message you when the court gives a new date.""");
        assertThatThrownBy(() -> MessageTemplate.NEXT_DATE_CHANGED.render(List.of("only one")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

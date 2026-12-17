package org.example;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Rules about the schema itself, checked on the real database Flyway builds. */
class SchemaIT extends AbstractIntegrationTest {

    @Test
    void everyMomentIsStoredWithATimeZone() {
        // TIMESTAMP without a zone means "local time of some machine": ambiguous. Use TIMESTAMPTZ (+ Instant).
        List<String> withoutZone = jdbc.queryForList("""
                SELECT table_name || '.' || column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND data_type = 'timestamp without time zone'
                  AND table_name <> 'flyway_schema_history'
                """, String.class);
        assertThat(withoutZone).isEmpty();
    }

    @Test
    void courtDaysStayPlainDates() {
        List<String> dateColumns = jdbc.queryForList("""
                SELECT column_name FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'legal_cases' AND data_type = 'date'
                """, String.class);
        assertThat(dateColumns).contains("next_hearing_date", "previous_hearing_date", "filing_date");
    }
}

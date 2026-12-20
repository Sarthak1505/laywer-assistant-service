package org.example.domain.entity.enums;

/**
 * The case facts change detection watches. Stored by name in case_history.field_changed;
 * each one is something a lawyer wants to be told about.
 */
public enum CaseField {
    NEXT_HEARING_DATE,
    CASE_STAGE,
    CASE_STATUS,
    COURT,        // court name and courtroom number: the case moved to another court
    JUDGE,
    ORDER_COUNT   // grew = a new order was uploaded
}

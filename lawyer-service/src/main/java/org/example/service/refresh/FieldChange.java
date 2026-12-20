package org.example.service.refresh;

import org.example.domain.entity.enums.CaseField;

/** One fact about a case that differs between what we stored and what eCourts shows now. */
public record FieldChange(CaseField field, String oldValue, String newValue) {
}

package org.example.domain.entity.enums;

/**
 * Status of a case on eCourts. Matches the scraper's "caseStatus" output.
 */
public enum CaseStatus {
    PENDING,
    DISPOSED,
    TRANSFERRED,
    UNKNOWN
}

package org.example.domain.entity.enums;

/**
 * Which party a lawyer represents in a case. Two lawyers on the same case
 * (one per side) each get their own LawyerCase row.
 */
public enum CaseSide {
    PETITIONER,
    RESPONDENT,
    UNKNOWN
}

package org.example.domain.repository;

import org.example.domain.entity.enums.UncheckedReason;

import java.time.LocalDate;
import java.util.UUID;

/** One unchecked case with the lawyer's name and the case's title (UncheckedCaseRepository.findRows). */
public record UncheckedRow(UUID lawyerId, String lawyerName, String cnr, String title, LocalDate hearingDate,
                           UncheckedReason reason) {
}

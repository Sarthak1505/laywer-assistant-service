package org.example.domain.repository;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One row per lawyer with something due, straight from the database (grouped in SQL, so even
 * with every case due Java receives one small row per lawyer, not one per case).
 *
 * @param oldestDueDate the most overdue hearing: the priority, oldest first
 */
public record LawyerDueSummary(UUID lawyerId, String name, long dueCases, LocalDate oldestDueDate) {
}

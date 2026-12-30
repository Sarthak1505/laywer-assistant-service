package org.example.domain.repository;

import org.example.domain.entity.UncheckedCase;
import org.example.domain.entity.enums.UncheckedReason;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface UncheckedCaseRepository extends JpaRepository<UncheckedCase, UUID> {

    /** Rows not sent and not resolved yet for these cases: the ones a fresh read may make untrue. */
    List<UncheckedCase> findByCaseIdInAndSentAtIsNullAndResolvedAtIsNull(Collection<UUID> caseIds);

    /**
     * The report: rows still true (resolved ones are left out; sent ones stay, as the record of
     * what the lawyer was told), with the lawyer's name and the case's title. Full class name after
     * "new" (JPQL).
     */
    @Query("""
            SELECT new org.example.domain.repository.UncheckedRow(u.lawyerId, l.name, c.cnr, c.caseTitle,
                       u.hearingDate, u.reason)
            FROM UncheckedCase u, Lawyer l, LegalCase c
            WHERE l.id = u.lawyerId AND c.id = u.caseId AND u.runDate = :runDate AND u.resolvedAt IS NULL
            ORDER BY l.name, u.hearingDate, c.cnr
            """)
    List<UncheckedRow> findRows(@Param("runDate") LocalDate runDate);

    /** The morning's rows nobody has been told about yet, and still true: what LA-15 sends. */
    List<UncheckedCase> findByRunDateAndSentAtIsNullAndResolvedAtIsNullOrderByHearingDate(LocalDate runDate);

    boolean existsByLawyerIdAndCaseIdAndRunDate(UUID lawyerId, UUID caseId, LocalDate runDate);

    /** "eCourts hasn't published the date" is sent once per hearing, not every morning. */
    boolean existsByLawyerIdAndCaseIdAndHearingDateAndReason(UUID lawyerId, UUID caseId, LocalDate hearingDate,
                                                             UncheckedReason reason);
}

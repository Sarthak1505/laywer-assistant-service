package org.example.domain.repository;

import org.example.domain.entity.LawyerCase;
import org.example.domain.entity.enums.CaseStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Replaces the removed @OneToMany lists: both directions of the lawyer <-> case
 * relationship are queries here, filtered in the database.
 */
public interface LawyerCaseRepository extends JpaRepository<LawyerCase, UUID> {

    boolean existsByLawyerIdAndLegalCaseId(UUID lawyerId, UUID legalCaseId);

    /** A lawyer's cases that they still track. */
    List<LawyerCase> findByLawyerIdAndTrackedTrue(UUID lawyerId);

    /** The lawyers to notify when a case changes. */
    List<LawyerCase> findByLegalCaseIdAndTrackedTrue(UUID legalCaseId);

    /**
     * A lawyer's tracked cases with the case data loaded in the same query (JOIN FETCH), so
     * reading lc.getLegalCase() needs no further query and no open transaction.
     */
    @Query("""
            SELECT lc FROM LawyerCase lc JOIN FETCH lc.legalCase
            WHERE lc.lawyer.id = :lawyerId AND lc.tracked = true
            """)
    List<LawyerCase> findTrackedWithCase(@Param("lawyerId") UUID lawyerId);

    /** All of a lawyer's links, tracked or not, with the case loaded: what a refresh compares against. */
    @Query("""
            SELECT lc FROM LawyerCase lc JOIN FETCH lc.legalCase
            WHERE lc.lawyer.id = :lawyerId
            """)
    List<LawyerCase> findAllWithCase(@Param("lawyerId") UUID lawyerId);

    /**
     * Every active lawyer with at least one due case, most overdue first. The same rule as
     * RefreshPlanner.isDue (an integration test checks the two agree):
     * tracked, not closed, next hearing date on or before today.
     * Uses idx_legal_cases_next_hearing; measured 42 ms at 1M cases (0.3 s if every case is due).
     *
     * Keep the FULL class name after "new": this is JPQL inside a string, read by Hibernate at
     * startup, and Java imports don't apply to it. "new LawyerDueSummary(" fails with
     * "Could not resolve class 'LawyerDueSummary' named for instantiation" and the app won't start.
     */
    @Query("""
            SELECT new org.example.domain.repository.LawyerDueSummary(
                       l.id, l.name, count(lc), min(c.nextHearingDate))
            FROM LawyerCase lc JOIN lc.legalCase c JOIN lc.lawyer l
            WHERE lc.tracked = true
              AND l.active = true
              AND c.nextHearingDate <= :today
              AND (c.caseStatus IS NULL OR c.caseStatus NOT IN :closed)
            GROUP BY l.id, l.name
            ORDER BY min(c.nextHearingDate), l.id
            """)
    List<LawyerDueSummary> findLawyersWithDueCases(@Param("today") LocalDate today,
                                                   @Param("closed") Collection<CaseStatus> closedStatuses);
}

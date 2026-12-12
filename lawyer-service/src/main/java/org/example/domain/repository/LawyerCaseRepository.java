package org.example.domain.repository;

import org.example.domain.entity.LawyerCase;
import org.springframework.data.jpa.repository.JpaRepository;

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
}

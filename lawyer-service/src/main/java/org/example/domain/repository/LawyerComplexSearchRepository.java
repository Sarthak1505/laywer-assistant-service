package org.example.domain.repository;

import org.example.domain.entity.LawyerComplexSearch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LawyerComplexSearchRepository extends JpaRepository<LawyerComplexSearch, UUID> {

    Optional<LawyerComplexSearch> findByLawyerIdAndCourtComplexCode(UUID lawyerId, String courtComplexCode);
}

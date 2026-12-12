package org.example.domain.repository;

import org.example.domain.entity.CaseHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Used by change detection (next step); declared now so the data layer is complete. */
public interface CaseHistoryRepository extends JpaRepository<CaseHistory, UUID> {
}

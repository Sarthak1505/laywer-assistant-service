package org.example.domain.repository;

import org.example.domain.entity.CaseHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** One row per changed field, written by change detection (RefreshService). */
public interface CaseHistoryRepository extends JpaRepository<CaseHistory, UUID> {
}

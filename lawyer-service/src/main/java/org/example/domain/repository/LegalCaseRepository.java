package org.example.domain.repository;

import org.example.domain.entity.LegalCase;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LegalCaseRepository extends JpaRepository<LegalCase, UUID> {

    /** A case is stored once per CNR; this is how a scrape finds the stored copy. */
    Optional<LegalCase> findByCnr(String cnr);
}

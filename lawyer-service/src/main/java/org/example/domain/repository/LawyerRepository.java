package org.example.domain.repository;

import org.example.domain.entity.Lawyer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LawyerRepository extends JpaRepository<Lawyer, UUID> {

    boolean existsByBarNumber(String barNumber);

    Optional<Lawyer> findByBarNumber(String barNumber);
}

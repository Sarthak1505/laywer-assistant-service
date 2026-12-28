package org.example.domain.repository;

import org.example.domain.entity.Lawyer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LawyerRepository extends JpaRepository<Lawyer, UUID> {

    boolean existsByBarNumber(String barNumber);

    Optional<Lawyer> findByBarNumber(String barNumber);

    /** Every active lawyer, oldest first (the Sunday discovery run). */
    @Query("SELECT l.id FROM Lawyer l WHERE l.active = true ORDER BY l.onboardedAt, l.id")
    List<UUID> findActiveIds();

    /**
     * After a refresh: updates only these columns, straight in the database, without loading the
     * lawyer. "+ :added" adds to whatever the total is at that moment, so nothing changed in the
     * meantime is overwritten. Returns 0 if the lawyer no longer exists.
     */
    @Modifying
    @Query("""
            UPDATE Lawyer l
            SET l.lastRefreshedAt = :now, l.updatedAt = :now,
                l.totalCasesTracked = l.totalCasesTracked + :added
            WHERE l.id = :id
            """)
    int recordRefresh(@Param("id") UUID id, @Param("now") Instant now, @Param("added") int added);

    /** Adds a court the lawyer practises in (LA-12), only if it isn't there yet. Returns 1 if added. */
    @Modifying
    @Query(value = """
            UPDATE lawyers
            SET court_complex_codes = array_append(coalesce(court_complex_codes, '{}'), CAST(:code AS text))
            WHERE id = :id AND NOT (CAST(:code AS text) = ANY (coalesce(court_complex_codes, '{}')))
            """, nativeQuery = true)
    int addCourtComplex(@Param("id") UUID id, @Param("code") String code);

    /** Removes a court from the lawyer's list. Returns 1 if it was there. */
    @Modifying
    @Query(value = """
            UPDATE lawyers
            SET court_complex_codes = array_remove(court_complex_codes, CAST(:code AS text))
            WHERE id = :id AND CAST(:code AS text) = ANY (coalesce(court_complex_codes, '{}'))
            """, nativeQuery = true)
    int removeCourtComplex(@Param("id") UUID id, @Param("code") String code);
}

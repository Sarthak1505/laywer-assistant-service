package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** When one of a lawyer's court complexes was last searched on eCourts. */
@Entity
@Table(name = "lawyer_complex_searches",
        uniqueConstraints = @UniqueConstraint(name = "uk_lawyer_complex_searches", columnNames = {"lawyer_id", "court_complex_code"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LawyerComplexSearch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lawyer_id", nullable = false)
    private Lawyer lawyer;
    @Column(name = "court_complex_code", nullable = false)
    private String courtComplexCode;
    @Column(name = "last_searched_at", nullable = false)
    private Instant lastSearchedAt;
}

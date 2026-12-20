package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.example.domain.entity.enums.CaseSide;

import java.time.Instant;
import java.util.UUID;

/**
 * Links a lawyer to a case they appear in. The case data itself lives once in
 * LegalCase (unique by CNR); everything that differs per lawyer lives here.
 */
@Entity
@Table(
        name = "lawyer_cases",
        uniqueConstraints = @UniqueConstraint(name = "uk_lawyer_cases_lawyer_case", columnNames = {"lawyer_id", "case_id"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LawyerCase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lawyer_id", nullable = false)
    private Lawyer lawyer;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "case_id", nullable = false)
    private LegalCase legalCase;
    @Enumerated(EnumType.STRING)
    @Column(name = "side", nullable = false)
    @Builder.Default
    private CaseSide side = CaseSide.UNKNOWN;
    // each lawyer decides for themselves whether to keep tracking a case
    @Column(name = "tracked", nullable = false)
    @Builder.Default
    private Boolean tracked = true;
    // notifications go to each lawyer separately
    @Column(name = "last_notified_at")
    private Instant lastNotifiedAt;
    @Column(name = "added_at")
    private Instant addedAt;
    // set when the case stops appearing in this lawyer's search results; cleared when it's seen again
    @Column(name = "missing_since")
    private Instant missingSince;
}

package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.example.domain.entity.enums.UncheckedReason;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A case whose new date a lawyer still doesn't have after the morning run, and why (LA-11). */
@Entity
@Table(name = "unchecked_cases",
        uniqueConstraints = @UniqueConstraint(name = "uk_unchecked_cases", columnNames = {"lawyer_id", "case_id", "run_date"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UncheckedCase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "lawyer_id", nullable = false)
    private UUID lawyerId;
    @Column(name = "case_id", nullable = false)
    private UUID caseId;
    @Column(name = "run_date", nullable = false)
    private LocalDate runDate;
    @Column(name = "hearing_date", nullable = false)
    private LocalDate hearingDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false)
    private UncheckedReason reason;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "sent_at")
    private Instant sentAt;
    /** Set when a refresh made this row untrue before it was sent: it is kept, but never sent. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;
}

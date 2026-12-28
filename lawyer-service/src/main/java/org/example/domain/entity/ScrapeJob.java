package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.example.domain.entity.enums.JobStatus;
import org.example.domain.entity.enums.RunType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One lawyer's refresh in one run (LA-11). See V5__scrape_jobs.sql. */
@Entity
@Table(name = "scrape_jobs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ScrapeJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "lawyer_id", nullable = false)
    private UUID lawyerId;
    @Enumerated(EnumType.STRING)
    @Column(name = "run_type", nullable = false)
    private RunType runType;
    @Column(name = "run_date", nullable = false)
    private LocalDate runDate;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private JobStatus status;
    @Column(name = "priority_date")
    private LocalDate priorityDate;
    @Column(name = "attempts", nullable = false)
    private int attempts;
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
    @Column(name = "deadline", nullable = false)
    private Instant deadline;
    @Column(name = "last_reason")
    private String lastReason;
    @Column(name = "last_error")
    private String lastError;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result", columnDefinition = "jsonb")
    private Map<String, Object> result;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "started_at")
    private Instant startedAt;
    @Column(name = "finished_at")
    private Instant finishedAt;
    /** DISCOVERY only: the courts to search; null = all of the lawyer's courts (V6). */
    @Column(name = "court_complex_codes", columnDefinition = "text[]")
    private List<String> courtComplexCodes;
}

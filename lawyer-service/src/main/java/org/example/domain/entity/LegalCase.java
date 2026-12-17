package org.example.domain.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.example.domain.entity.enums.CaseStatus;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table(name = "legal_cases")
public class LegalCase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @Column(name = "cnr", unique = true, nullable = false)
    private String cnr;
    @Column(name = "case_title")
    private String caseTitle;
    @Column(name = "case_type")
    private String caseType;
    @Column(name = "case_number")
    private String caseNumber;
    @Column(name = "case_year")
    private String caseYear;
    @Enumerated(EnumType.STRING)
    @Column(name = "case_status")
    private CaseStatus caseStatus;
    @Column(name = "case_stage")
    private String caseStage;
    @Column(name = "court_code")
    private String courtCode;
    // "1140025" (Judicial Complex, Sohna): the evening refresh searches only complexes with due cases
    @Column(name = "court_complex_code")
    private String courtComplexCode;
    @Column(name = "court_name")
    private String courtName;
    @Column(name = "court_number")
    private String courtNumber;
    @Column(name = "judge_name")
    private String judgeName;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "petitioners", columnDefinition = "text[]")
    private List<String> petitioners;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "respondents", columnDefinition = "text[]")
    private List<String> respondents;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "petitioner_advocates", columnDefinition = "text[]")
    private List<String> petitionerAdvocates;
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "respondent_advocates", columnDefinition = "text[]")
    private List<String> respondentAdvocates;
    // eCourts gives court days without a time or zone, so LocalDate (DATE). Moments below are Instant (TIMESTAMPTZ, UTC).
    @Column(name = "next_hearing_date")
    private LocalDate nextHearingDate;
    @Column(name = "previous_hearing_date")
    private LocalDate previousHearingDate;
    @Column(name = "first_hearing_date")
    private LocalDate firstHearingDate;
    @Column(name = "filing_date")
    private LocalDate filingDate;
    @Column(name = "decision_date")
    private LocalDate decisionDate;
    @Column(name = "order_count")
    @Builder.Default
    private Integer orderCount = 0;
    @Column(name = "hearing_count")
    @Builder.Default
    private Integer hearingCount = 0;
    // tracked and lastNotifiedAt are per lawyer, so they live in LawyerCase
    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;
    // the scraper's full JSON for this case, kept for diffing on the next refresh
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "last_scraped_data", columnDefinition = "jsonb")
    private Map<String, Object> lastScrapedData;
    @Column(name = "created_at")
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

}

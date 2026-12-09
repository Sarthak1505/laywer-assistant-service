-- V1: lawyers, cases (once per CNR), the lawyer <-> case link, and change history.
-- Flyway runs this once on startup and records it in flyway_schema_history.
-- Never edit this file after it has run anywhere: add V2__..., V3__... instead.

-- One row per advocate
CREATE TABLE lawyers (
    id                  UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name                TEXT         NOT NULL,
    bar_number          TEXT         NOT NULL,
    state_code          TEXT         NOT NULL,
    district            TEXT         NOT NULL,
    court_complex_codes TEXT[],
    whatsapp_number     TEXT         NOT NULL,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    total_cases_tracked INTEGER      NOT NULL DEFAULT 0,
    onboarded_at        TIMESTAMP,
    last_refreshed_at   TIMESTAMP,
    updated_at          TIMESTAMP,
    CONSTRAINT uk_lawyers_bar_number UNIQUE (bar_number)
);

-- One row per case (CNR), shared by every lawyer on it; no lawyer column here
CREATE TABLE legal_cases (
    id                    UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    cnr                   VARCHAR(16) NOT NULL,
    case_title            TEXT,
    case_type             TEXT,
    case_number           TEXT,
    case_year             TEXT,
    case_status           VARCHAR(20),
    case_stage            TEXT,
    court_code            VARCHAR(6),
    court_name            TEXT,
    court_number          TEXT,
    judge_name            TEXT,
    petitioners           TEXT[],
    respondents           TEXT[],
    petitioner_advocates  TEXT[],
    respondent_advocates  TEXT[],
    next_hearing_date     DATE,
    previous_hearing_date DATE,
    first_hearing_date    DATE,
    filing_date           DATE,
    decision_date         DATE,
    order_count           INTEGER     NOT NULL DEFAULT 0,
    hearing_count         INTEGER     NOT NULL DEFAULT 0,
    last_checked_at       TIMESTAMP,
    last_scraped_data     JSONB,
    created_at            TIMESTAMP,
    updated_at            TIMESTAMP,
    CONSTRAINT uk_legal_cases_cnr UNIQUE (cnr),
    CONSTRAINT ck_legal_cases_status
        CHECK (case_status IN ('PENDING', 'DISPOSED', 'TRANSFERRED', 'UNKNOWN'))
);

-- Evening refresh: "cases whose hearing date has arrived or passed"
CREATE INDEX idx_legal_cases_next_hearing ON legal_cases (next_hearing_date);

-- One row per (lawyer, case) pair: "this lawyer appears in this case"
CREATE TABLE lawyer_cases (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lawyer_id        UUID        NOT NULL REFERENCES lawyers (id) ON DELETE CASCADE,
    case_id          UUID        NOT NULL REFERENCES legal_cases (id) ON DELETE CASCADE,
    side             VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    tracked          BOOLEAN     NOT NULL DEFAULT TRUE,
    last_notified_at TIMESTAMP,
    added_at         TIMESTAMP,
    CONSTRAINT uk_lawyer_cases_lawyer_case UNIQUE (lawyer_id, case_id),
    CONSTRAINT ck_lawyer_cases_side CHECK (side IN ('PETITIONER', 'RESPONDENT', 'UNKNOWN'))
);

-- "Who is on this case?" (notifications). "This lawyer's cases" already uses the
-- unique constraint's index, because lawyer_id is its first column.
CREATE INDEX idx_lawyer_cases_case ON lawyer_cases (case_id);

-- One row per field that changed in a refresh
CREATE TABLE case_history (
    id            UUID      PRIMARY KEY DEFAULT gen_random_uuid(),
    case_id       UUID      NOT NULL REFERENCES legal_cases (id) ON DELETE CASCADE,
    field_changed TEXT      NOT NULL,
    old_value     TEXT,
    new_value     TEXT,
    change_source TEXT      NOT NULL DEFAULT 'SCRAPER',
    detected_at   TIMESTAMP NOT NULL DEFAULT now()
);

-- "Changes to this case, newest first" and "changes in the last 24 hours"
CREATE INDEX idx_case_history_case_detected ON case_history (case_id, detected_at DESC);

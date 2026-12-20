-- V4: what change detection (LA-10) must remember between evening refreshes.

-- A tracked case that stopped appearing in this lawyer's search results: disposed, transferred,
-- or the lawyer is no longer on it. Per lawyer (the link), not per case: another lawyer on the
-- same case may still see it. Cleared as soon as the case shows up again.
ALTER TABLE lawyer_cases ADD COLUMN missing_since TIMESTAMPTZ;

-- When each of a lawyer's complexes was last searched. Every search lists ALL of the lawyer's
-- cases there, so it doubles as new-case discovery; the weekly run (LA-12) only needs to search
-- complexes not searched in the last 7 days.
CREATE TABLE lawyer_complex_searches (
    id                 UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lawyer_id          UUID        NOT NULL REFERENCES lawyers (id) ON DELETE CASCADE,
    court_complex_code VARCHAR(7)  NOT NULL,
    last_searched_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_lawyer_complex_searches UNIQUE (lawyer_id, court_complex_code)
);

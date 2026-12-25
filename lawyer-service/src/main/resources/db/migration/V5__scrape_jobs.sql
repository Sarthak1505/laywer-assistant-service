-- V5: the job queue that runs the refreshes (LA-11). One worker, on the operator's laptop for
-- the pilot, works through it one lawyer at a time while a human types the CAPTCHAs.

-- One row per lawyer per run (night 10 PM, morning catch-up 8 AM). Kept after it finishes, so
-- "what happened last night?" is one query; rows older than 30 days are deleted.
CREATE TABLE scrape_jobs (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lawyer_id       UUID        NOT NULL REFERENCES lawyers (id) ON DELETE CASCADE,
    run_type        VARCHAR(10) NOT NULL,          -- NIGHT / MORNING
    run_date        DATE        NOT NULL,          -- the court day the run belongs to (IST)
    status          VARCHAR(10) NOT NULL,          -- PENDING / RUNNING / DONE / FAILED / EXPIRED
    priority_date   DATE,                          -- most overdue hearing: oldest first
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,          -- retries and the "blocked" pause push this out
    deadline        TIMESTAMPTZ NOT NULL,          -- when the run's window closes: not started after this
    last_reason     VARCHAR(30),                   -- why the last attempt failed (ScrapeFailedException.Reason)
    last_error      TEXT,
    result          JSONB,                         -- summary of the refresh when DONE
    created_at      TIMESTAMPTZ NOT NULL,
    started_at      TIMESTAMPTZ,
    finished_at     TIMESTAMPTZ
);

-- At most one open job per lawyer: enqueueing twice (or a manual enqueue during a run) adds nothing
CREATE UNIQUE INDEX uq_scrape_jobs_open_per_lawyer ON scrape_jobs (lawyer_id) WHERE status IN ('PENDING', 'RUNNING');
CREATE INDEX idx_scrape_jobs_ready ON scrape_jobs (status, next_attempt_at);
CREATE INDEX idx_scrape_jobs_run_date ON scrape_jobs (run_date);

-- Each scheduled run, once it has started: the worker enqueues a run only if its row isn't here
-- yet, and builds the morning's "couldn't check" report once (reported_at).
CREATE TABLE scrape_runs (
    run_type    VARCHAR(10) NOT NULL,
    run_date    DATE        NOT NULL,
    started_at  TIMESTAMPTZ NOT NULL,
    reported_at TIMESTAMPTZ,
    PRIMARY KEY (run_type, run_date)
);

-- After the morning run: cases whose new date we still don't have, and why. LA-15 sends one
-- WhatsApp message per lawyer from the rows still open (sent_at and resolved_at empty), grouped by
-- reason. A row is resolved, not deleted, when a later refresh makes it untrue before it is sent:
-- the lawyer is never told something we already know is wrong, and the row still shows what happened.
CREATE TABLE unchecked_cases (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lawyer_id    UUID        NOT NULL REFERENCES lawyers (id) ON DELETE CASCADE,
    case_id      UUID        NOT NULL REFERENCES legal_cases (id) ON DELETE CASCADE,
    run_date     DATE        NOT NULL,
    hearing_date DATE        NOT NULL,          -- the hearing whose next date is missing
    reason       VARCHAR(30) NOT NULL,          -- ECOURTS_UNAVAILABLE / NOT_PUBLISHED / NOT_FETCHED
    created_at   TIMESTAMPTZ NOT NULL,
    sent_at      TIMESTAMPTZ,                   -- when the lawyer was told (LA-15); never changed afterwards
    resolved_at  TIMESTAMPTZ,                   -- when a refresh made it untrue before it was sent
    CONSTRAINT uk_unchecked_cases UNIQUE (lawyer_id, case_id, run_date)
);

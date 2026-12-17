-- V3: every "moment" column becomes TIMESTAMPTZ (stored as an exact instant, in UTC).
-- Before: TIMESTAMP without a time zone, filled with LocalDateTime.now(), i.e. the clock of
-- whatever machine ran the app (IST on a laptop, UTC on most servers): same column, mixed meanings.
-- Values written so far came from a laptop in India, so they are read as IST while converting.
-- Court dates (next_hearing_date etc.) stay DATE: a court day has no time and no zone.

ALTER TABLE lawyers
    ALTER COLUMN onboarded_at      TYPE TIMESTAMPTZ USING onboarded_at      AT TIME ZONE 'Asia/Kolkata',
    ALTER COLUMN last_refreshed_at TYPE TIMESTAMPTZ USING last_refreshed_at AT TIME ZONE 'Asia/Kolkata',
    ALTER COLUMN updated_at        TYPE TIMESTAMPTZ USING updated_at        AT TIME ZONE 'Asia/Kolkata';

ALTER TABLE legal_cases
    ALTER COLUMN last_checked_at TYPE TIMESTAMPTZ USING last_checked_at AT TIME ZONE 'Asia/Kolkata',
    ALTER COLUMN created_at      TYPE TIMESTAMPTZ USING created_at      AT TIME ZONE 'Asia/Kolkata',
    ALTER COLUMN updated_at      TYPE TIMESTAMPTZ USING updated_at      AT TIME ZONE 'Asia/Kolkata';

ALTER TABLE lawyer_cases
    ALTER COLUMN last_notified_at TYPE TIMESTAMPTZ USING last_notified_at AT TIME ZONE 'Asia/Kolkata',
    ALTER COLUMN added_at         TYPE TIMESTAMPTZ USING added_at         AT TIME ZONE 'Asia/Kolkata';

-- now() is already an exact instant; with TIMESTAMPTZ it is stored as one
ALTER TABLE case_history
    ALTER COLUMN detected_at TYPE TIMESTAMPTZ USING detected_at AT TIME ZONE 'Asia/Kolkata';

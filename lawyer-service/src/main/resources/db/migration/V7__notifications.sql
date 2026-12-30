-- V7: the notifications outbox (LA-15). A refresh or the morning report writes the message here,
-- in the same transaction as the change it reports; a separate sender (every 30 s) sends it. The
-- sender only logs for now: WhatsApp comes with LA-16, behind the same table.

CREATE TABLE notifications (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    lawyer_id       UUID        NOT NULL REFERENCES lawyers (id) ON DELETE CASCADE,
    template        VARCHAR(40) NOT NULL,          -- MessageTemplate: the approved WhatsApp template
    variables       TEXT[]      NOT NULL,          -- {{1}}, {{2}}, ... in order
    body            TEXT        NOT NULL,          -- the text as the lawyer reads it
    message_date    DATE        NOT NULL,          -- the day (IST) it was queued
    status          VARCHAR(10) NOT NULL,          -- PENDING / SENT / FAILED
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL,
    sent_at         TIMESTAMPTZ,
    -- Never the same message to the same lawyer twice in a day
    CONSTRAINT uk_notifications_once_a_day UNIQUE (lawyer_id, message_date, body)
);

CREATE INDEX idx_notifications_ready ON notifications (status, next_attempt_at);
CREATE INDEX idx_notifications_date ON notifications (message_date);

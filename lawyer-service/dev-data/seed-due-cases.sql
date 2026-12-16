-- LOCAL TESTING ONLY. Never run against a real/production database.
-- Adds FAKE cases so GET /v1/admin/due-cases and /v1/admin/lawyers/{id}/due-cases have something
-- to show. Dates are relative to today, so the result is the same whatever day you run it.
-- Every fake CNR contains "99990" and the fake lawyer's bar number starts with "SAMPLE/":
-- remove-sample-data.sql deletes exactly those, and Yashdeep's real cases are never changed.
--
-- Run:  docker exec -i lawyer-pg psql -U postgres -d lawyerAssistant < dev-data/seed-due-cases.sql

BEGIN;

-- A second, fake lawyer (to see ordering and a case shared by two lawyers)
INSERT INTO lawyers (name, bar_number, state_code, district, whatsapp_number, court_complex_codes, onboarded_at)
VALUES ('Sample Advocate', 'SAMPLE/1/2020', 'Haryana', 'Gurugram', '9000000000', ARRAY['1140024', '1140025'], now())
ON CONFLICT (bar_number) DO NOTHING;

-- Fake cases. (cnr, title, status, next hearing, complex)
INSERT INTO legal_cases (cnr, case_title, case_type, case_number, case_year, case_status, next_hearing_date,
                         court_code, court_complex_code, created_at, updated_at)
VALUES
  ('HRGRA09999012026', 'SAMPLE: Hearing yesterday vs Test',   'CS', '9001', '2026', 'PENDING',  current_date - 1, 'HRGRA0', '1140025', now(), now()),
  ('HRGRA09999022026', 'SAMPLE: Hearing today vs Test',       'CS', '9002', '2026', 'PENDING',  current_date,     'HRGRA0', '1140025', now(), now()),
  ('HRGRA09999032026', 'SAMPLE: Hearing tomorrow vs Test',    'CS', '9003', '2026', 'PENDING',  current_date + 1, 'HRGRA0', '1140025', now(), now()),
  ('HRGRA09999042026', 'SAMPLE: Disposed case vs Test',       'CS', '9004', '2026', 'DISPOSED', current_date - 5, 'HRGRA0', '1140025', now(), now()),
  ('HRGRA09999052026', 'SAMPLE: Untracked case vs Test',      'CS', '9005', '2026', 'PENDING',  current_date - 5, 'HRGRA0', '1140025', now(), now()),
  ('HRGRA09999062026', 'SAMPLE: No next date vs Test',        'CS', '9006', '2026', 'PENDING',  NULL,             'HRGRA0', '1140025', now(), now()),
  ('HRGR029999072026', 'SAMPLE: Overdue 10 days vs Test',     'CS', '9007', '2026', 'PENDING',  current_date - 10,'HRGR02', '1140024', now(), now())
ON CONFLICT (cnr) DO NOTHING;

-- Links: which lawyer is on which fake case
INSERT INTO lawyer_cases (lawyer_id, case_id, tracked, added_at)
SELECT l.id, c.id, x.tracked, now()
FROM (VALUES
        ('PH/2624/2024',  'HRGRA09999012026', true),    -- Yashdeep: yesterday     → due
        ('PH/2624/2024',  'HRGRA09999022026', true),    -- Yashdeep: today         → due
        ('PH/2624/2024',  'HRGRA09999032026', true),    -- Yashdeep: tomorrow      → skip
        ('PH/2624/2024',  'HRGRA09999042026', true),    -- Yashdeep: disposed      → skip
        ('PH/2624/2024',  'HRGRA09999052026', false),   -- Yashdeep: untracked     → ignored
        ('PH/2624/2024',  'HRGRA09999062026', true),    -- Yashdeep: no date       → skip
        ('SAMPLE/1/2020', 'HRGR029999072026', true),    -- Sample: 10 days overdue → due (District Court)
        ('SAMPLE/1/2020', 'HRGRA09999012026', true)     -- Sample shares "yesterday" with Yashdeep → due for both
     ) AS x(bar_number, cnr, tracked)
JOIN lawyers l     ON l.bar_number = x.bar_number
JOIN legal_cases c ON c.cnr = x.cnr
ON CONFLICT (lawyer_id, case_id) DO NOTHING;

COMMIT;

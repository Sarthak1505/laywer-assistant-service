-- Removes everything seed-due-cases.sql added (links and history go with them: ON DELETE CASCADE).
-- Yashdeep's real cases and links are not touched.
-- Run:  docker exec -i lawyer-pg psql -U postgres -d lawyerAssistant < dev-data/remove-sample-data.sql
BEGIN;
DELETE FROM legal_cases WHERE cnr LIKE 'HRGR__99990%';
DELETE FROM lawyers     WHERE bar_number LIKE 'SAMPLE/%';
COMMIT;

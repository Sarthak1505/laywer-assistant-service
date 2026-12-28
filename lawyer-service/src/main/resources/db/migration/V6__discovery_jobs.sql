-- V6: the Sunday new-case discovery run (LA-12). A refresh only searches courts with a due case;
-- once a week every lawyer's courts are searched so new cases (and cases that ended) are found.

-- Which courts a DISCOVERY job searches. NULL = all of the lawyer's courts when the job runs
-- (the Sunday run); a list = only these (a court the lawyer just added). NULL for refresh jobs.
ALTER TABLE scrape_jobs ADD COLUMN court_complex_codes TEXT[];

-- One open job per lawyer PER KIND: a discovery job never blocks tonight's date refresh, or the
-- other way round. The worker still runs one job at a time (one browser).
DROP INDEX uq_scrape_jobs_open_per_lawyer;
CREATE UNIQUE INDEX uq_scrape_jobs_open_per_lawyer
    ON scrape_jobs (lawyer_id, (run_type = 'DISCOVERY')) WHERE status IN ('PENDING', 'RUNNING');

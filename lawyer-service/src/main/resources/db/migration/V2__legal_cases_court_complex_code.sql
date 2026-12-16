-- V2: which court complex a case is in, as a real column.
-- The evening refresh searches only the complexes where a lawyer has due cases, so it must
-- know each case's complex. Until now this was only inside last_scraped_data (JSON).

ALTER TABLE legal_cases ADD COLUMN court_complex_code VARCHAR(7);

-- Cases saved before V2: take the code from the scraper output stored with them.
UPDATE legal_cases
SET    court_complex_code = last_scraped_data ->> 'courtComplexCode'
WHERE  court_complex_code IS NULL
  AND  last_scraped_data ->> 'courtComplexCode' IS NOT NULL;

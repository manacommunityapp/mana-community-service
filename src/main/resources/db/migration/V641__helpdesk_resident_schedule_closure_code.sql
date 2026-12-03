-- Resident scheduling preference and server-issued ticket completion code.
ALTER TABLE helpdesk_ticket
    ADD COLUMN IF NOT EXISTS preferred_time_slot VARCHAR(120);

ALTER TABLE helpdesk_ticket
    ADD COLUMN IF NOT EXISTS closure_otp VARCHAR(6);

ALTER TABLE helpdesk_ticket
    ADD COLUMN IF NOT EXISTS location_area VARCHAR(120);

ALTER TABLE helpdesk_ticket
    ADD COLUMN IF NOT EXISTS sub_category VARCHAR(80);

-- Backfill active legacy requests so residents can complete sign-off.
UPDATE helpdesk_ticket
SET closure_otp = lpad(floor(random() * 1000000)::int::text, 6, '0')
WHERE closure_otp IS NULL
  AND status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED');

-- Billing is now one invoice per flat, so an owner of two flats has two lines in the same run.
ALTER TABLE billing_run_line_item DROP CONSTRAINT IF EXISTS uq_billing_run_flat;
CREATE UNIQUE INDEX IF NOT EXISTS uq_billing_run_resident_flat
    ON billing_run_line_item (billing_run_id, resident_id, flat_no);

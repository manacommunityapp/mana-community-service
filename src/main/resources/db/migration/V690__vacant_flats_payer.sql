-- The account billed for registered flats that have no owner on record.
ALTER TABLE community_billing_settings ADD COLUMN IF NOT EXISTS vacant_flats_payer_email VARCHAR(255);

-- Explicit per-community GST registration and statutory turnover configuration
-- for RWA maintenance tax determination (replaces misuse of Community.active).
ALTER TABLE community_billing_settings
    ADD COLUMN IF NOT EXISTS gst_registered BOOLEAN,
    ADD COLUMN IF NOT EXISTS annual_turnover NUMERIC(14, 2),
    ADD COLUMN IF NOT EXISTS gst_turnover_threshold NUMERIC(14, 2) DEFAULT 2000000.00;

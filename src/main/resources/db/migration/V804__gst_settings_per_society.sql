-- GST settings used to be one record for everyone. A record can now name its society; the one without a society
-- stays as it is, and is what a society goes by until it saves its own.
ALTER TABLE cfbos_tax_config ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE UNIQUE INDEX IF NOT EXISTS uq_cfbos_tax_config_community ON cfbos_tax_config (community_id);

-- The society a billing run is for, so its invoices follow that society's settings. Older runs name none.
ALTER TABLE cfbos_billing_run ADD COLUMN IF NOT EXISTS community_id BIGINT;

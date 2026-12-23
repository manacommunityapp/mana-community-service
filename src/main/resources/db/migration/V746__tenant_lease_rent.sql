-- Lease manager (Property OS): rent and deposit on the tenant record, next to its lease dates.
ALTER TABLE tenant_records ADD COLUMN IF NOT EXISTS monthly_rent NUMERIC(12, 2);
ALTER TABLE tenant_records ADD COLUMN IF NOT EXISTS deposit_amount NUMERIC(12, 2);

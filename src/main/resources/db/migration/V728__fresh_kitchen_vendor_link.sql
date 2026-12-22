-- Tie Fresh kitchen production capacities and batches to real Fresh vendors (vms_vendors)
-- and backfill any legacy free-text vendor_id / vendor_name rows that match a vendor.
ALTER TABLE IF EXISTS manacommunity.vendor_production_capacity
    ADD COLUMN IF NOT EXISTS vms_vendor_id BIGINT REFERENCES manacommunity.vms_vendors(id);

ALTER TABLE IF EXISTS manacommunity.food_production_batch
    ADD COLUMN IF NOT EXISTS vms_vendor_id BIGINT REFERENCES manacommunity.vms_vendors(id);

CREATE INDEX IF NOT EXISTS idx_vendor_cap_vms_vendor_date
    ON manacommunity.vendor_production_capacity(vms_vendor_id, production_date);

CREATE INDEX IF NOT EXISTS idx_batch_vms_vendor_date
    ON manacommunity.food_production_batch(vms_vendor_id, production_date);

UPDATE manacommunity.vendor_production_capacity c
SET vms_vendor_id = v.id
FROM manacommunity.vms_vendors v
WHERE c.vms_vendor_id IS NULL
  AND (
      TRIM(c.vendor_id) = CAST(v.id AS VARCHAR(64))
      OR (v.slug IS NOT NULL AND LOWER(TRIM(c.vendor_id)) = LOWER(TRIM(v.slug)))
      OR (c.vendor_name IS NOT NULL AND LOWER(TRIM(c.vendor_name)) = LOWER(TRIM(v.business_name)))
  );

UPDATE manacommunity.food_production_batch b
SET vms_vendor_id = v.id
FROM manacommunity.vms_vendors v
WHERE b.vms_vendor_id IS NULL
  AND (
      TRIM(b.vendor_id) = CAST(v.id AS VARCHAR(64))
      OR (v.slug IS NOT NULL AND LOWER(TRIM(b.vendor_id)) = LOWER(TRIM(v.slug)))
  );

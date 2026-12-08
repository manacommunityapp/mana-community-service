-- V679: Add procurement workflow metadata columns to existing VMS tables

ALTER TABLE vms_purchase_requests
    ADD COLUMN IF NOT EXISTS category       VARCHAR(100),
    ADD COLUMN IF NOT EXISTS approval_notes VARCHAR(1000);

ALTER TABLE vms_goods_receipts
    ADD COLUMN IF NOT EXISTS vehicle_number VARCHAR(40),
    ADD COLUMN IF NOT EXISTS challan_number VARCHAR(60),
    ADD COLUMN IF NOT EXISTS invoice_number VARCHAR(60);

ALTER TABLE vms_goods_receipt_items
    ADD COLUMN IF NOT EXISTS unit_price   NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS batch_number VARCHAR(60),
    ADD COLUMN IF NOT EXISTS expiry_date  DATE;

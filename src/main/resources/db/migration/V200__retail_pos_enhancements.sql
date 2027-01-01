-- Retail POS enhancements: walk-in sales (nullable party_id), barcode/unit fields, discount/GST/tender tracking

ALTER TABLE manacommunity.retail_orders
    ALTER COLUMN party_id DROP NOT NULL;

ALTER TABLE manacommunity.retail_orders
    ADD COLUMN IF NOT EXISTS payment_method VARCHAR(30),
    ADD COLUMN IF NOT EXISTS payment_status VARCHAR(20),
    ADD COLUMN IF NOT EXISTS discount_percent NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS tax_rate_percent NUMERIC(5,2),
    ADD COLUMN IF NOT EXISTS subtotal NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS discount_amount NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS tax_amount NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS net_payable NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS tendered_amount NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS change_amount NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS notes VARCHAR(300);

ALTER TABLE manacommunity.retail_products
    ADD COLUMN IF NOT EXISTS barcode VARCHAR(80),
    ADD COLUMN IF NOT EXISTS unit VARCHAR(30);

CREATE INDEX IF NOT EXISTS idx_retail_product_barcode
    ON manacommunity.retail_products(community_id, barcode);

-- V709: Customer product enquiries and indicative/enquiry pricing modes for Mana Jewellery Hub

ALTER TABLE IF EXISTS jewellery_product
    ADD COLUMN IF NOT EXISTS price_type VARCHAR(20) NOT NULL DEFAULT 'FIXED',
    ADD COLUMN IF NOT EXISTS occasion   VARCHAR(40);

CREATE TABLE IF NOT EXISTS jewellery_enquiry (
    id                BIGSERIAL PRIMARY KEY,
    enquiry_ref       VARCHAR(40) NOT NULL UNIQUE,
    user_id           BIGINT REFERENCES app_user(id) ON DELETE SET NULL,
    product_id        BIGINT NOT NULL REFERENCES jewellery_product(id) ON DELETE CASCADE,
    vendor_id         BIGINT NOT NULL REFERENCES jewellery_vendor_profile(id) ON DELETE CASCADE,
    customer_name     VARCHAR(150) NOT NULL,
    customer_phone    VARCHAR(25),
    message           TEXT,
    preferred_channel VARCHAR(20) NOT NULL DEFAULT 'WHATSAPP',
    status            VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    created_at        TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_je_vendor_created ON jewellery_enquiry (vendor_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_je_user_created   ON jewellery_enquiry (user_id, created_at DESC);

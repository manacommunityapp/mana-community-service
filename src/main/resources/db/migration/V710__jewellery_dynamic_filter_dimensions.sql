-- V710: Separate style/finish dimension & made-to-order flag for dynamic jewellery catalogue filters

ALTER TABLE IF EXISTS jewellery_product
    ADD COLUMN IF NOT EXISTS style         VARCHAR(40),
    ADD COLUMN IF NOT EXISTS made_to_order BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_jp_style ON jewellery_product (style, status);

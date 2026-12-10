-- Discounts set ahead of a month's billing, and the amount each bill had taken off.
CREATE TABLE IF NOT EXISTS finance_scheduled_discount (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    billing_month VARCHAR(7) NOT NULL,
    discount_type VARCHAR(10) NOT NULL,
    discount_value NUMERIC(12, 2) NOT NULL,
    reason VARCHAR(200) NOT NULL,
    cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_finance_scheduled_discount_month
    ON finance_scheduled_discount (community_id, billing_month);

ALTER TABLE billing_run_line_item ADD COLUMN IF NOT EXISTS discount_amount NUMERIC(12, 2) DEFAULT 0;

-- Personal Finance Receipts & Bill Parity Hardening

CREATE TABLE IF NOT EXISTS personal_finance_receipts (
    id VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    transaction_id VARCHAR(64),
    name VARCHAR(255) NOT NULL,
    image_url VARCHAR(1000) NOT NULL,
    amount NUMERIC(15, 2),
    receipt_date DATE,
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_pf_receipts_user ON personal_finance_receipts(user_id);
CREATE INDEX IF NOT EXISTS idx_pf_receipts_tx ON personal_finance_receipts(transaction_id);

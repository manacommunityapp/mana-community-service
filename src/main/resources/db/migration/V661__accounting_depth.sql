-- A resident's report of a payment made outside the app, waiting for the office to verify it.
CREATE TABLE IF NOT EXISTS offline_payment_claim (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    invoice_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    resident_name VARCHAR(150),
    flat_number VARCHAR(40),
    mode VARCHAR(20) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    reference_no VARCHAR(80),
    paid_on DATE NOT NULL,
    proof_url VARCHAR(500),
    note VARCHAR(300),
    status VARCHAR(20) NOT NULL,
    decided_by VARCHAR(150),
    decided_at TIMESTAMP,
    decision_note VARCHAR(300),
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_offline_payment_claim_scope ON offline_payment_claim (community_id, status);
CREATE INDEX IF NOT EXISTS idx_offline_payment_claim_invoice ON offline_payment_claim (invoice_id);

-- Per-society invoice branding, late-fee rule and advance handling.
CREATE TABLE IF NOT EXISTS community_billing_settings (
    community_id BIGINT PRIMARY KEY,
    society_name VARCHAR(150),
    address VARCHAR(300),
    gstin VARCHAR(20),
    footer_text VARCHAR(300),
    upi_id VARCHAR(100),
    show_upi_qr BOOLEAN NOT NULL DEFAULT FALSE,
    auto_use_advance BOOLEAN NOT NULL DEFAULT FALSE,
    late_fee_type VARCHAR(10) NOT NULL DEFAULT 'NONE',
    late_fee_value NUMERIC(12,2) NOT NULL DEFAULT 0,
    late_fee_grace_days INTEGER NOT NULL DEFAULT 0,
    late_fee_cap NUMERIC(12,2),
    late_fee_due_days INTEGER NOT NULL DEFAULT 15,
    updated_at TIMESTAMP NOT NULL,
    updated_by BIGINT
);

-- A late fee is raised as its own invoice, linked here to the overdue invoice it came from.
CREATE TABLE IF NOT EXISTS maintenance_late_fee (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    source_invoice_id BIGINT NOT NULL,
    fee_invoice_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    assessed_on DATE NOT NULL,
    status VARCHAR(10) NOT NULL,
    waived_by VARCHAR(150),
    waived_at TIMESTAMP,
    waive_reason VARCHAR(300)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_maintenance_late_fee_source ON maintenance_late_fee (source_invoice_id);
CREATE INDEX IF NOT EXISTS idx_maintenance_late_fee_scope ON maintenance_late_fee (community_id, assessed_on);

-- The society's own fixed deposits.
CREATE TABLE IF NOT EXISTS fixed_deposit (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    bank_name VARCHAR(120) NOT NULL,
    account_ref VARCHAR(40),
    principal NUMERIC(14,2) NOT NULL,
    interest_rate NUMERIC(6,3) NOT NULL,
    start_date DATE NOT NULL,
    maturity_date DATE NOT NULL,
    compounding VARCHAR(12) NOT NULL,
    purpose VARCHAR(150),
    auto_renew BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(12) NOT NULL,
    closed_on DATE,
    closed_amount NUMERIC(14,2),
    notes VARCHAR(300),
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_fixed_deposit_scope ON fixed_deposit (community_id, status, maturity_date);

-- The cash box the office keeps for small payments.
CREATE TABLE IF NOT EXISTS petty_cash_entry (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    entry_date DATE NOT NULL,
    kind VARCHAR(10) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    category VARCHAR(60),
    description VARCHAR(300) NOT NULL,
    voucher_no VARCHAR(40),
    paid_to VARCHAR(150),
    status VARCHAR(10) NOT NULL,
    voided_by VARCHAR(150),
    void_reason VARCHAR(300),
    recorded_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_petty_cash_entry_scope ON petty_cash_entry (community_id, entry_date);

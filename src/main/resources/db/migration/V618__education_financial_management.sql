-- Education finance uses Mana's shared finance invoice and ledger engine while each
-- revenue stream retains an explicit owner book.
ALTER TABLE general_ledger_entry ADD COLUMN IF NOT EXISTS fund_owner_type VARCHAR(30) NOT NULL DEFAULT 'COMMUNITY';
ALTER TABLE general_ledger_entry ADD COLUMN IF NOT EXISTS fund_owner_id BIGINT;
UPDATE general_ledger_entry SET fund_owner_id = community_id WHERE fund_owner_id IS NULL;
ALTER TABLE general_ledger_entry ALTER COLUMN fund_owner_id SET NOT NULL;
DROP INDEX IF EXISTS ux_gle_reference_account;
CREATE UNIQUE INDEX IF NOT EXISTS ux_gle_owner_reference_account
    ON general_ledger_entry (community_id, fund_owner_type, fund_owner_id, reference_type, reference_id, account_code)
    WHERE reference_type IS NOT NULL AND reference_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_gle_fund_owner_date
    ON general_ledger_entry (community_id, fund_owner_type, fund_owner_id, entry_date);

ALTER TABLE finance_invoice ADD COLUMN IF NOT EXISTS fund_owner_type VARCHAR(30) NOT NULL DEFAULT 'COMMUNITY';
ALTER TABLE finance_invoice ADD COLUMN IF NOT EXISTS fund_owner_id BIGINT;
ALTER TABLE finance_invoice ADD COLUMN IF NOT EXISTS related_entity_type VARCHAR(40);
ALTER TABLE finance_invoice ADD COLUMN IF NOT EXISTS related_entity_id BIGINT;
UPDATE finance_invoice SET fund_owner_id = community_id WHERE fund_owner_id IS NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_fee_structures (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    name VARCHAR(160) NOT NULL,
    currency VARCHAR(8) NOT NULL DEFAULT 'INR',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','ACTIVE','ARCHIVED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    FOREIGN KEY (institution_id, community_id) REFERENCES manacommunity.education_institutions(id, community_id),
    FOREIGN KEY (academic_year_id, institution_id, community_id) REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    UNIQUE (id, institution_id, community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_fee_structure_lines (
    id BIGSERIAL PRIMARY KEY,
    structure_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_structures(id) ON DELETE CASCADE,
    community_id BIGINT NOT NULL,
    fee_code VARCHAR(40) NOT NULL,
    description VARCHAR(200) NOT NULL,
    amount NUMERIC(14,2) NOT NULL CHECK (amount >= 0),
    account_code VARCHAR(10) NOT NULL DEFAULT '4100',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (structure_id, fee_code)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_installment_plans (
    id BIGSERIAL PRIMARY KEY,
    structure_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_structures(id) ON DELETE CASCADE,
    community_id BIGINT NOT NULL,
    sequence_number INTEGER NOT NULL CHECK (sequence_number > 0),
    name VARCHAR(100) NOT NULL,
    due_date DATE NOT NULL,
    percentage NUMERIC(5,2) NOT NULL CHECK (percentage > 0 AND percentage <= 100),
    UNIQUE (structure_id, sequence_number)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_student_fee_awards (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    award_type VARCHAR(20) NOT NULL CHECK (award_type IN ('SCHOLARSHIP','CONCESSION')),
    description VARCHAR(200) NOT NULL,
    amount NUMERIC(14,2) CHECK (amount >= 0),
    percentage NUMERIC(5,2) CHECK (percentage >= 0 AND percentage <= 100),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    review_note VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    FOREIGN KEY (student_id, institution_id, community_id) REFERENCES manacommunity.education_students(id, institution_id, community_id),
    FOREIGN KEY (academic_year_id, institution_id, community_id) REFERENCES manacommunity.education_academic_years(id, institution_id, community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_fee_invoices (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    structure_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_structures(id),
    installment_id BIGINT REFERENCES manacommunity.education_installment_plans(id),
    invoice_id BIGINT NOT NULL UNIQUE REFERENCES finance_invoice(id),
    gross_amount NUMERIC(14,2) NOT NULL CHECK (gross_amount >= 0),
    discount_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
    net_amount NUMERIC(14,2) NOT NULL CHECK (net_amount >= 0),
    paid_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (paid_amount >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','PARTIAL','PAID','VOID','REFUND_PENDING','REFUNDED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    FOREIGN KEY (student_id, institution_id, community_id) REFERENCES manacommunity.education_students(id, institution_id, community_id),
    FOREIGN KEY (academic_year_id, institution_id, community_id) REFERENCES manacommunity.education_academic_years(id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_fee_invoice_due ON manacommunity.education_fee_invoices(institution_id, community_id, status, created_at);
CREATE TABLE IF NOT EXISTS manacommunity.education_fee_payments (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    fee_invoice_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_invoices(id),
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    method VARCHAR(20) NOT NULL CHECK (method IN ('CASH','BANK_TRANSFER','CHEQUE','UPI','GATEWAY')),
    reference VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('RECORDED','PENDING_VERIFICATION','VERIFIED','REJECTED','REFUNDED')),
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    verified_by BIGINT REFERENCES manacommunity.app_user(id),
    verified_at TIMESTAMPTZ,
    gateway_payment_id VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (community_id, method, reference)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_gateway_payment ON manacommunity.education_fee_payments(gateway_payment_id) WHERE gateway_payment_id IS NOT NULL;
CREATE TABLE IF NOT EXISTS manacommunity.education_fee_refunds (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    fee_invoice_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_invoices(id),
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','PAID')),
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    payment_reference VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS manacommunity.education_expenses (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    expense_date DATE NOT NULL,
    category VARCHAR(80) NOT NULL,
    description VARCHAR(300) NOT NULL,
    vendor_name VARCHAR(160),
    amount NUMERIC(14,2) NOT NULL CHECK (amount > 0),
    reference VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'RECORDED' CHECK (status IN ('RECORDED','VOID')),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (institution_id, reference)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_finance_audit (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    action VARCHAR(40) NOT NULL,
    entity_type VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

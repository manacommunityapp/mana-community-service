CREATE TABLE IF NOT EXISTS staff_vendor_contract (
    id                     BIGSERIAL PRIMARY KEY,
    vendor_id              BIGINT         NOT NULL,
    vendor_name            VARCHAR(200)   NOT NULL,
    community_id           BIGINT         NOT NULL,
    staff_count            INT            NOT NULL DEFAULT 0,
    category_wise          TEXT,
    monthly_rate           DECIMAL(14, 2) NOT NULL DEFAULT 0,
    daily_rate             DECIMAL(10, 2) NOT NULL DEFAULT 0,
    billing_type           VARCHAR(30)    NOT NULL DEFAULT 'FIXED_MONTHLY',
    penalty_per_absent_day DECIMAL(10, 2) NOT NULL DEFAULT 0,
    start_date             DATE           NOT NULL,
    end_date               DATE,
    status                 VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    created_at             TIMESTAMP      NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_svc_community ON staff_vendor_contract (community_id, status);
CREATE INDEX IF NOT EXISTS idx_svc_vendor    ON staff_vendor_contract (vendor_id, status);

CREATE TABLE IF NOT EXISTS staff_vendor_invoice (
    id               BIGSERIAL PRIMARY KEY,
    contract_id      BIGINT         NOT NULL,
    vendor_id        BIGINT         NOT NULL,
    community_id     BIGINT         NOT NULL,
    invoice_month    VARCHAR(7)     NOT NULL,
    total_staff_days INT            NOT NULL DEFAULT 0,
    total_amount     DECIMAL(14, 2) NOT NULL DEFAULT 0,
    penalty_amount   DECIMAL(14, 2) NOT NULL DEFAULT 0,
    tds_amount       DECIMAL(14, 2) NOT NULL DEFAULT 0,
    net_payable      DECIMAL(14, 2) NOT NULL DEFAULT 0,
    status           VARCHAR(30)    NOT NULL DEFAULT 'DRAFT',
    generated_at     TIMESTAMP      NOT NULL DEFAULT NOW(),
    approved_at      TIMESTAMP,
    approved_by      BIGINT,

    CONSTRAINT uk_vendor_invoice_month UNIQUE (contract_id, invoice_month)
);

CREATE INDEX IF NOT EXISTS idx_svi_community ON staff_vendor_invoice (community_id, status);

CREATE TABLE IF NOT EXISTS staff_vendor_invoice_line (
    id                BIGSERIAL PRIMARY KEY,
    invoice_id        BIGINT         NOT NULL,
    staff_id          BIGINT         NOT NULL,
    staff_name        VARCHAR(200)   NOT NULL,
    present_days      INT            NOT NULL DEFAULT 0,
    absent_days       INT            NOT NULL DEFAULT 0,
    daily_rate        DECIMAL(10, 2) NOT NULL DEFAULT 0,
    gross_amount      DECIMAL(14, 2) NOT NULL DEFAULT 0,
    penalty_deduction DECIMAL(14, 2) NOT NULL DEFAULT 0,
    line_total        DECIMAL(14, 2) NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_svil_invoice ON staff_vendor_invoice_line (invoice_id);

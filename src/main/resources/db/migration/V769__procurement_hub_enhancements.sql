-- Procurement Hub Enhancements:
-- 1. Cross-community BulkBuy pooling + commitment community tracking
-- 2. Supplier complaint/performance response fields
-- 3. Closed-loop Goods Receipts (GRN), Supplier Invoices, and MSME Finance Connect applications

ALTER TABLE bulk_buy_campaigns
    ADD COLUMN IF NOT EXISTS cross_community BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS participating_community_ids VARCHAR(500);

ALTER TABLE bulk_buy_commitments
    ADD COLUMN IF NOT EXISTS community_id BIGINT;

ALTER TABLE supplier_performance_events
    ADD COLUMN IF NOT EXISTS supplier_response VARCHAR(800),
    ADD COLUMN IF NOT EXISTS supplier_responded_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS procurement_goods_receipts (
    id                 BIGSERIAL PRIMARY KEY,
    grn_number         VARCHAR(40)   NOT NULL UNIQUE,
    po_id              BIGINT        NOT NULL REFERENCES procurement_purchase_orders(id) ON DELETE CASCADE,
    po_number          VARCHAR(30)   NOT NULL,
    supplier_id        BIGINT        NOT NULL,
    community_id       BIGINT        NOT NULL,
    received_quantity  INTEGER       NOT NULL DEFAULT 0,
    rejected_quantity  INTEGER       NOT NULL DEFAULT 0,
    delivery_challan   VARCHAR(80),
    vehicle_number     VARCHAR(40),
    proof_url          VARCHAR(500),
    inspection_notes   VARCHAR(800),
    return_reason      VARCHAR(400),
    status             VARCHAR(20)   NOT NULL DEFAULT 'RECEIVED',
    received_by        VARCHAR(120)  NOT NULL,
    received_at        TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_at         TIMESTAMP     NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_proc_grn_po        ON procurement_goods_receipts(po_id);
CREATE INDEX IF NOT EXISTS idx_proc_grn_community ON procurement_goods_receipts(community_id);

CREATE TABLE IF NOT EXISTS procurement_supplier_invoices (
    id                   BIGSERIAL PRIMARY KEY,
    invoice_number       VARCHAR(60)    NOT NULL,
    po_id                BIGINT         NOT NULL REFERENCES procurement_purchase_orders(id) ON DELETE CASCADE,
    po_number            VARCHAR(30)    NOT NULL,
    supplier_id          BIGINT         NOT NULL,
    community_id         BIGINT         NOT NULL,
    invoice_date         DATE           NOT NULL,
    sub_total            NUMERIC(14,2)  NOT NULL,
    gst_amount           NUMERIC(14,2)  NOT NULL DEFAULT 0,
    total_amount         NUMERIC(14,2)  NOT NULL,
    attachment_url       VARCHAR(500),
    payment_voucher_ref  VARCHAR(80),
    status               VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    notes                VARCHAR(600),
    submitted_by         VARCHAR(120),
    approved_by          VARCHAR(120),
    paid_at              TIMESTAMP,
    created_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    UNIQUE (community_id, supplier_id, invoice_number)
);

CREATE INDEX IF NOT EXISTS idx_proc_inv_po        ON procurement_supplier_invoices(po_id);
CREATE INDEX IF NOT EXISTS idx_proc_inv_community ON procurement_supplier_invoices(community_id);
CREATE INDEX IF NOT EXISTS idx_proc_inv_status    ON procurement_supplier_invoices(status);

CREATE TABLE IF NOT EXISTS msme_finance_applications (
    id                 BIGSERIAL PRIMARY KEY,
    community_id       BIGINT         NOT NULL,
    applicant_user_id  BIGINT         NOT NULL,
    applicant_name     VARCHAR(120)   NOT NULL,
    applicant_phone    VARCHAR(30),
    product_id         VARCHAR(60)    NOT NULL,
    product_title      VARCHAR(160)   NOT NULL,
    partner_name       VARCHAR(100)   NOT NULL,
    requested_amount   NUMERIC(14,2),
    tenure_months      INTEGER,
    gst_number         VARCHAR(30),
    notes              VARCHAR(800),
    status             VARCHAR(30)    NOT NULL DEFAULT 'REQUESTED',
    partner_reference  VARCHAR(80),
    created_at         TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP      NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_msme_fin_community ON msme_finance_applications(community_id);
CREATE INDEX IF NOT EXISTS idx_msme_fin_status    ON msme_finance_applications(status);

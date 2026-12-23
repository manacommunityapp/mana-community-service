-- Vyapar-style GST sales invoices that a vendor issues to its own customers (Mana Partner).
CREATE TABLE IF NOT EXISTS vendor_gst_profile (
    vendor_id       BIGINT       PRIMARY KEY,
    legal_name      VARCHAR(150) NOT NULL,
    gstin           VARCHAR(15),
    state_code      VARCHAR(2)   NOT NULL,
    address         VARCHAR(400),
    invoice_prefix  VARCHAR(4)   NOT NULL DEFAULT 'INV',
    counter_fy      VARCHAR(5),
    counter_last    INT          NOT NULL DEFAULT 0,
    updated_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS vendor_sales_invoice (
    id               BIGSERIAL     PRIMARY KEY,
    vendor_id        BIGINT        NOT NULL,
    community_id     BIGINT,
    invoice_number   VARCHAR(16)   NOT NULL,
    financial_year   VARCHAR(5)    NOT NULL,
    invoice_date     DATE          NOT NULL,
    document_type    VARCHAR(20)   NOT NULL,
    supplier_name    VARCHAR(150)  NOT NULL,
    supplier_gstin   VARCHAR(15),
    supplier_state   VARCHAR(2)    NOT NULL,
    supplier_address VARCHAR(400),
    buyer_name       VARCHAR(150)  NOT NULL,
    buyer_gstin      VARCHAR(15),
    buyer_phone      VARCHAR(15),
    buyer_address    VARCHAR(400),
    place_of_supply  VARCHAR(2)    NOT NULL,
    taxable_total    NUMERIC(14, 2) NOT NULL,
    cgst_total       NUMERIC(14, 2) NOT NULL,
    sgst_total       NUMERIC(14, 2) NOT NULL,
    igst_total       NUMERIC(14, 2) NOT NULL,
    round_off        NUMERIC(6, 2)  NOT NULL,
    grand_total      NUMERIC(14, 2) NOT NULL,
    status           VARCHAR(20)   NOT NULL DEFAULT 'ISSUED',
    paid_at          TIMESTAMP,
    cancel_reason    VARCHAR(300),
    notes            VARCHAR(500),
    created_at       TIMESTAMP     NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_vendor_invoice_number UNIQUE (vendor_id, financial_year, invoice_number)
);
CREATE INDEX IF NOT EXISTS idx_vendor_sales_invoice_date ON vendor_sales_invoice(vendor_id, invoice_date);

CREATE TABLE IF NOT EXISTS vendor_sales_invoice_line (
    id            BIGSERIAL     PRIMARY KEY,
    invoice_id    BIGINT        NOT NULL REFERENCES vendor_sales_invoice(id) ON DELETE CASCADE,
    description   VARCHAR(200)  NOT NULL,
    hsn_sac       VARCHAR(8),
    quantity      NUMERIC(12, 3) NOT NULL,
    unit          VARCHAR(10),
    rate          NUMERIC(12, 2) NOT NULL,
    taxable_value NUMERIC(14, 2) NOT NULL,
    gst_rate      NUMERIC(5, 2)  NOT NULL,
    cgst          NUMERIC(14, 2) NOT NULL,
    sgst          NUMERIC(14, 2) NOT NULL,
    igst          NUMERIC(14, 2) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_vendor_sales_invoice_line ON vendor_sales_invoice_line(invoice_id);

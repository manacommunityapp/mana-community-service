-- Maps portions of a payment to individual invoices for partial-payment support.
CREATE TABLE IF NOT EXISTS cfbos_invoice_payment_allocation (
    id               BIGSERIAL PRIMARY KEY,
    payment_id       BIGINT         NOT NULL,
    invoice_id       BIGINT         NOT NULL,
    allocated_amount DECIMAL(18, 2) NOT NULL,
    allocation_date  DATE           NOT NULL,
    notes            VARCHAR(500),
    created_by       BIGINT,
    created_at       TIMESTAMP      NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ipa_payment ON cfbos_invoice_payment_allocation (payment_id);
CREATE INDEX IF NOT EXISTS idx_ipa_invoice ON cfbos_invoice_payment_allocation (invoice_id);

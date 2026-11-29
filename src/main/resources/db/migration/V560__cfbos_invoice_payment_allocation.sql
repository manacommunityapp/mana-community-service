-- Maps portions of a payment to individual invoices for partial-payment support.
CREATE TABLE IF NOT EXISTS cfbos_invoice_payment_allocation (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    payment_id       BIGINT         NOT NULL,
    invoice_id       BIGINT         NOT NULL,
    allocated_amount DECIMAL(18, 2) NOT NULL,
    allocation_date  DATE           NOT NULL,
    notes            VARCHAR(500),
    created_by       BIGINT,
    created_at       DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    INDEX idx_ipa_payment (payment_id),
    INDEX idx_ipa_invoice (invoice_id),

    CONSTRAINT fk_ipa_payment FOREIGN KEY (payment_id) REFERENCES cfbos_payment (id),
    CONSTRAINT fk_ipa_invoice FOREIGN KEY (invoice_id) REFERENCES cfbos_invoice (id)
);

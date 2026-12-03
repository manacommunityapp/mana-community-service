-- Native campus canteen checkout reuses the education fee/payment ledger.
ALTER TABLE manacommunity.education_fee_invoices ALTER COLUMN structure_id DROP NOT NULL;
ALTER TABLE manacommunity.education_canteen_orders
    ADD COLUMN fee_invoice_id BIGINT UNIQUE REFERENCES manacommunity.education_fee_invoices(id);
ALTER TABLE manacommunity.education_payroll_runs
    ADD COLUMN payout_reference VARCHAR(120),
    ADD COLUMN payout_method VARCHAR(30);
ALTER TABLE manacommunity.education_fee_refunds
    DROP CONSTRAINT education_fee_refunds_status_check,
    ADD CONSTRAINT education_fee_refunds_status_check CHECK (status IN ('PENDING','APPROVED','REJECTED','PROCESSING','PAID')),
    ADD COLUMN gateway_payment_id VARCHAR(100),
    ADD COLUMN gateway_refund_id VARCHAR(100);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_gateway_refund ON manacommunity.education_fee_refunds(gateway_refund_id) WHERE gateway_refund_id IS NOT NULL;

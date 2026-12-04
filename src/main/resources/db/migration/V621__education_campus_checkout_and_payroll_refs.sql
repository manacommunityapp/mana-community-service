-- Native campus canteen checkout reuses the education fee/payment ledger.
ALTER TABLE manacommunity.education_fee_invoices ALTER COLUMN structure_id DROP NOT NULL;
ALTER TABLE manacommunity.education_canteen_orders
    ADD COLUMN IF NOT EXISTS fee_invoice_id BIGINT REFERENCES manacommunity.education_fee_invoices(id);
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'education_canteen_orders_fee_invoice_id_key'
          AND conrelid = 'manacommunity.education_canteen_orders'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_canteen_orders
            ADD CONSTRAINT education_canteen_orders_fee_invoice_id_key UNIQUE (fee_invoice_id);
    END IF;
END $$;
ALTER TABLE manacommunity.education_payroll_runs
    ADD COLUMN IF NOT EXISTS payout_reference VARCHAR(120),
    ADD COLUMN IF NOT EXISTS payout_method VARCHAR(30);
ALTER TABLE manacommunity.education_fee_refunds
    DROP CONSTRAINT IF EXISTS education_fee_refunds_status_check;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'education_fee_refunds_status_check'
          AND conrelid = 'manacommunity.education_fee_refunds'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_fee_refunds
            ADD CONSTRAINT education_fee_refunds_status_check CHECK (status IN ('PENDING','APPROVED','REJECTED','PROCESSING','PAID'));
    END IF;
END $$;
ALTER TABLE manacommunity.education_fee_refunds
    ADD COLUMN IF NOT EXISTS gateway_payment_id VARCHAR(100),
    ADD COLUMN IF NOT EXISTS gateway_refund_id VARCHAR(100);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_gateway_refund ON manacommunity.education_fee_refunds(gateway_refund_id) WHERE gateway_refund_id IS NOT NULL;

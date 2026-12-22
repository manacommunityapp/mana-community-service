-- Track sending a started refund to the payment provider. A refund used to stop at REFUND_PENDING:
-- nothing sent it to Cashfree or credited Mana Pay. The dispatcher records the amount, when it was
-- sent, how many tries it took and the last error, and retries refunds that did not go out.
ALTER TABLE IF EXISTS payment_order ADD COLUMN IF NOT EXISTS pending_refund_amount NUMERIC(14, 2);
ALTER TABLE IF EXISTS payment_order ADD COLUMN IF NOT EXISTS refund_requested_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE IF EXISTS payment_order ADD COLUMN IF NOT EXISTS refund_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE IF EXISTS payment_order ADD COLUMN IF NOT EXISTS refund_error VARCHAR(500);

CREATE INDEX IF NOT EXISTS idx_payment_order_refund_dispatch
    ON payment_order (status, refund_requested_at);

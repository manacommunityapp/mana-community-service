-- V555: Partial delivery status and order-refund entity for MANA Fresh.

-- Extend the status check constraint to allow PARTIAL_DELIVERED.
-- fresh_order uses a VARCHAR column so we can safely add the new value
-- without an enum migration. If a CHECK constraint exists, drop and recreate it.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fresh_order_status_check'
    ) THEN
        ALTER TABLE fresh_order DROP CONSTRAINT fresh_order_status_check;
    END IF;
END $$;

ALTER TABLE fresh_order
    ADD CONSTRAINT fresh_order_status_check
    CHECK (status IN ('PENDING','CONFIRMED','OUT_FOR_DELIVERY','DELIVERED','PARTIAL_DELIVERED','CANCELLED'));

-- Refund records for partial fulfilment
CREATE TABLE IF NOT EXISTS fresh_order_refund (
    id              BIGSERIAL      PRIMARY KEY,
    order_id        BIGINT         NOT NULL REFERENCES fresh_order(id),
    order_item_id   BIGINT         REFERENCES fresh_order_item(id),
    reason          VARCHAR(30)    NOT NULL DEFAULT 'OTHER',
    ordered_qty     NUMERIC(10,3)  NOT NULL,
    delivered_qty   NUMERIC(10,3)  NOT NULL,
    refund_amount   NUMERIC(10,2)  NOT NULL,
    status          VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    notes           TEXT,
    processed_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_forr_reason    CHECK (reason IN ('ITEM_UNAVAILABLE','PARTIAL_QUANTITY','QUALITY_ISSUE','WRONG_ITEM','OTHER')),
    CONSTRAINT chk_forr_status    CHECK (status IN ('PENDING','APPROVED','PROCESSED','REJECTED')),
    CONSTRAINT chk_forr_qty       CHECK (delivered_qty >= 0 AND delivered_qty <= ordered_qty),
    CONSTRAINT chk_forr_amount    CHECK (refund_amount >= 0)
);

CREATE INDEX IF NOT EXISTS idx_for_order  ON fresh_order_refund (order_id);
CREATE INDEX IF NOT EXISTS idx_for_item   ON fresh_order_refund (order_item_id);
CREATE INDEX IF NOT EXISTS idx_for_status ON fresh_order_refund (status);

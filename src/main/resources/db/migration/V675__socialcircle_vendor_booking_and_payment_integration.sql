-- ============================================================================
-- V675: Social Circles Vendor Bookings, Expense Split Payment/GL Integration,
--       and Member UPI VPA + Idempotency Hardening
-- Schema: manacommunity
-- ============================================================================

-- 1. Member verified UPI VPA for non-custodial P2P settlements
ALTER TABLE manacommunity.kitty_circle_member
    ADD COLUMN IF NOT EXISTS upi_vpa VARCHAR(120);

-- 2. Structured pricing on curated vendor packages
ALTER TABLE manacommunity.kitty_vendor_package
    ADD COLUMN IF NOT EXISTS unit_price           NUMERIC(14,2),
    ADD COLUMN IF NOT EXISTS pricing_unit         VARCHAR(20) NOT NULL DEFAULT 'FIXED',
    ADD COLUMN IF NOT EXISTS gst_rate             NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS platform_fee_percent NUMERIC(5,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS hsn_sac_code         VARCHAR(20);

-- 3. Vendor package bookings (integrated with UnifiedPaymentOrderService + CFBOS GL)
CREATE TABLE IF NOT EXISTS manacommunity.kitty_vendor_booking (
    id                  BIGSERIAL PRIMARY KEY,
    circle_id           BIGINT NOT NULL REFERENCES manacommunity.kitty_circle(id) ON DELETE CASCADE,
    kitty_event_id      BIGINT REFERENCES manacommunity.kitty_event(id) ON DELETE SET NULL,
    package_id          BIGINT NOT NULL REFERENCES manacommunity.kitty_vendor_package(id),
    community_id        BIGINT NOT NULL REFERENCES manacommunity.community(id),
    booked_by_user_id   BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    vendor_id           BIGINT,
    guest_count         INTEGER NOT NULL DEFAULT 1 CHECK (guest_count > 0),
    event_date          DATE,
    base_amount         NUMERIC(14,2) NOT NULL CHECK (base_amount > 0),
    tax_amount          NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    platform_fee_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    total_amount        NUMERIC(14,2) NOT NULL CHECK (total_amount > 0),
    status              VARCHAR(30) NOT NULL DEFAULT 'PENDING_PAYMENT'
                        CHECK (status IN ('PENDING_PAYMENT', 'CONFIRMED', 'FULFILLED', 'CANCELLED', 'REFUNDED')),
    payment_status      VARCHAR(20) NOT NULL DEFAULT 'PENDING'
                        CHECK (payment_status IN ('PENDING', 'PAID', 'REFUNDED')),
    payment_order_id    BIGINT,
    journal_entry_id    BIGINT,
    notes               TEXT,
    created_at          TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_kitty_vendor_booking_circle
    ON manacommunity.kitty_vendor_booking(circle_id, status);
CREATE INDEX IF NOT EXISTS idx_kitty_vendor_booking_user
    ON manacommunity.kitty_vendor_booking(booked_by_user_id, payment_status);
CREATE INDEX IF NOT EXISTS idx_kitty_vendor_booking_comm
    ON manacommunity.kitty_vendor_booking(community_id, payment_status);

-- 4. Decouple member-pooled expenses from society EVENTS P&L
ALTER TABLE manacommunity.event_expense
    ADD COLUMN IF NOT EXISTS funding_source VARCHAR(30) NOT NULL DEFAULT 'SOCIETY_FUNDED',
    ADD COLUMN IF NOT EXISTS kitty_event_id BIGINT REFERENCES manacommunity.kitty_event(id) ON DELETE SET NULL;

-- 5. Payment/GL/Idempotency linkage on kitty_expense_share
ALTER TABLE manacommunity.kitty_expense_share
    ADD COLUMN IF NOT EXISTS community_id     BIGINT REFERENCES manacommunity.community(id),
    ADD COLUMN IF NOT EXISTS circle_id        BIGINT REFERENCES manacommunity.kitty_circle(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS kitty_event_id   BIGINT REFERENCES manacommunity.kitty_event(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS payment_order_id BIGINT,
    ADD COLUMN IF NOT EXISTS journal_entry_id BIGINT,
    ADD COLUMN IF NOT EXISTS payment_mode     VARCHAR(30),
    ADD COLUMN IF NOT EXISTS idempotency_key  VARCHAR(80);

CREATE UNIQUE INDEX IF NOT EXISTS uq_kitty_expense_share_idem
    ON manacommunity.kitty_expense_share(idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- Residents add money to their own Mana Pay wallet through the shared checkout (MANA_PAY_TOPUP).
-- The amount is fixed here when the top-up is created; the wallet is credited once, on confirmation.
CREATE TABLE IF NOT EXISTS mana_pay_topups (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             BIGINT         NOT NULL,
    community_id        BIGINT         NOT NULL,
    amount              NUMERIC(18, 2) NOT NULL CHECK (amount > 0),
    status              VARCHAR(20)    NOT NULL DEFAULT 'PENDING',
    payment_order_id    BIGINT,
    gateway_payment_id  VARCHAR(100),
    created_at          TIMESTAMP      NOT NULL DEFAULT NOW(),
    credited_at         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_mana_pay_topups_user ON mana_pay_topups (user_id, created_at DESC);

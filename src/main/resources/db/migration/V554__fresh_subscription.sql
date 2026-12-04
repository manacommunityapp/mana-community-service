-- V554: Subscription and vacation-pause infrastructure for MANA Fresh.

CREATE TABLE IF NOT EXISTS fresh_subscription (
    id                   BIGSERIAL   PRIMARY KEY,
    community_id         BIGINT      NOT NULL,
    resident_id          BIGINT      NOT NULL,
    vendor_id            BIGINT,
    status               VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    start_date           DATE        NOT NULL,
    end_date             DATE,
    delivery_days_mask   INT         NOT NULL DEFAULT 0,
    delivery_slot        VARCHAR(100),
    delivery_address     TEXT,
    daily_total_amount   NUMERIC(10,2),
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_fsub_status CHECK (status IN ('ACTIVE','PAUSED','CANCELLED')),
    CONSTRAINT chk_fsub_dates  CHECK (end_date IS NULL OR end_date >= start_date)
);

CREATE INDEX IF NOT EXISTS idx_fsub_resident  ON fresh_subscription (resident_id);
CREATE INDEX IF NOT EXISTS idx_fsub_community ON fresh_subscription (community_id);
CREATE INDEX IF NOT EXISTS idx_fsub_vendor    ON fresh_subscription (vendor_id);
CREATE INDEX IF NOT EXISTS idx_fsub_status    ON fresh_subscription (status);

-- ---- items ----
CREATE TABLE IF NOT EXISTS fresh_subscription_item (
    id                 BIGSERIAL      PRIMARY KEY,
    subscription_id    BIGINT         NOT NULL REFERENCES fresh_subscription(id),
    vendor_product_id  BIGINT         NOT NULL,
    quantity           NUMERIC(10,3)  NOT NULL,
    unit_of_measure    VARCHAR(20)    NOT NULL DEFAULT 'KG',
    unit_price         NUMERIC(10,2)  NOT NULL,

    CONSTRAINT chk_fsubi_qty CHECK (quantity > 0)
);

CREATE INDEX IF NOT EXISTS idx_fsubi_sub ON fresh_subscription_item (subscription_id);

-- ---- vacation pauses ----
CREATE TABLE IF NOT EXISTS fresh_subscription_pause (
    id               BIGSERIAL    PRIMARY KEY,
    subscription_id  BIGINT       NOT NULL REFERENCES fresh_subscription(id),
    pause_from       DATE         NOT NULL,
    pause_to         DATE         NOT NULL,
    reason           VARCHAR(500),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_fsubp_dates CHECK (pause_to >= pause_from)
);

CREATE INDEX IF NOT EXISTS idx_fsub_pause_sub    ON fresh_subscription_pause (subscription_id);
CREATE INDEX IF NOT EXISTS idx_fsub_pause_dates  ON fresh_subscription_pause (pause_from, pause_to);

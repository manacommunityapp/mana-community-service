-- Schema for clubhouse guest access and offline-capable POS tables.
-- These tables are mapped to the clubhouse schema by the corresponding JPA entities.

CREATE SCHEMA IF NOT EXISTS clubhouse;

CREATE TABLE IF NOT EXISTS clubhouse.facility_monthly_quotas (
    society_id     BIGINT NOT NULL,
    facility_code  VARCHAR(40) NOT NULL,
    flat_id        BIGINT NOT NULL,
    billing_month  VARCHAR(7) NOT NULL,
    free_limit     SMALLINT NOT NULL DEFAULT 2,
    free_consumed  SMALLINT NOT NULL DEFAULT 0,
    free_reserved  SMALLINT NOT NULL DEFAULT 0,
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (society_id, facility_code, flat_id, billing_month)
);

CREATE TABLE IF NOT EXISTS clubhouse.flat_tab_accounts (
    account_id              UUID PRIMARY KEY,
    society_id              BIGINT NOT NULL,
    flat_id                 BIGINT NOT NULL,
    unit_code               VARCHAR(40) NOT NULL,
    credit_limit_paise      BIGINT NOT NULL DEFAULT 1000000,
    unbilled_tab_paise      BIGINT NOT NULL DEFAULT 0,
    active_holds_paise      BIGINT NOT NULL DEFAULT 0,
    offline_floor_cap_paise BIGINT NOT NULL DEFAULT 150000,
    billing_preference      VARCHAR(40) NOT NULL DEFAULT 'WALLET_WITH_TAB_OVERFLOW',
    overdue_frozen          BOOLEAN NOT NULL DEFAULT FALSE,
    pin_hash                VARCHAR(128) NOT NULL,
    pin_failed_attempts     INTEGER NOT NULL DEFAULT 0,
    pin_locked_until        TIMESTAMPTZ,
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_flat_tab_society_unit
    ON clubhouse.flat_tab_accounts (society_id, unit_code);

CREATE TABLE IF NOT EXISTS clubhouse.guest_pass_pricing_rules (
    rule_id         UUID PRIMARY KEY,
    society_id      BIGINT NOT NULL,
    facility_code   VARCHAR(40) NOT NULL,
    day_category    VARCHAR(20) NOT NULL,
    unit_price_paise BIGINT NOT NULL,
    gst_bps         INTEGER NOT NULL DEFAULT 0,
    effective_from  DATE NOT NULL,
    effective_to    DATE
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_guest_pricing_lookup
    ON clubhouse.guest_pass_pricing_rules (society_id, facility_code, day_category, effective_from);

CREATE TABLE IF NOT EXISTS clubhouse.guest_access_passes (
    pass_id         UUID PRIMARY KEY,
    society_id      BIGINT NOT NULL,
    facility_code   VARCHAR(40) NOT NULL,
    flat_id         BIGINT NOT NULL,
    unit_code       VARCHAR(40) NOT NULL,
    billing_month   VARCHAR(7) NOT NULL,
    visit_date      DATE NOT NULL,
    guest_name      VARCHAR(140) NOT NULL,
    guest_phone     VARCHAR(24),
    pricing_tier    VARCHAR(30) NOT NULL,
    unit_price_paise BIGINT NOT NULL,
    gst_paise       BIGINT NOT NULL DEFAULT 0,
    total_paise     BIGINT NOT NULL,
    jti             VARCHAR(64) NOT NULL UNIQUE,
    qr_token        TEXT NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    entry_count     INTEGER NOT NULL DEFAULT 0,
    max_entries     INTEGER NOT NULL DEFAULT 1,
    valid_from      TIMESTAMPTZ NOT NULL,
    valid_until     TIMESTAMPTZ NOT NULL,
    consumed_at     TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_pass_flat_month
    ON clubhouse.guest_access_passes (society_id, flat_id, billing_month, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_clubhouse_pass_facility_status
    ON clubhouse.guest_access_passes (society_id, facility_code, status, consumed_at DESC);

CREATE TABLE IF NOT EXISTS clubhouse.pos_tab_challenges (
    challenge_id    UUID PRIMARY KEY,
    society_id      BIGINT NOT NULL,
    flat_id         BIGINT NOT NULL,
    unit_code       VARCHAR(40) NOT NULL,
    terminal_id     VARCHAR(60) NOT NULL,
    outlet_name     VARCHAR(120) NOT NULL,
    client_tx_uuid  VARCHAR(100) NOT NULL,
    subtotal_paise  BIGINT NOT NULL,
    gst_paise       BIGINT NOT NULL,
    total_paise     BIGINT NOT NULL,
    items_summary   VARCHAR(400) NOT NULL,
    auth_method     VARCHAR(30) NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    approved_by     VARCHAR(120),
    expires_at      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_pos_challenge_flat_status
    ON clubhouse.pos_tab_challenges (society_id, flat_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS clubhouse.pos_orders (
    order_id          UUID PRIMARY KEY,
    society_id        BIGINT NOT NULL,
    flat_id           BIGINT NOT NULL,
    unit_code         VARCHAR(40) NOT NULL,
    terminal_id       VARCHAR(60) NOT NULL,
    outlet_name       VARCHAR(120) NOT NULL,
    client_tx_uuid    VARCHAR(100) NOT NULL,
    challenge_id      UUID,
    items_summary     VARCHAR(400) NOT NULL,
    subtotal_paise    BIGINT NOT NULL,
    gst_paise         BIGINT NOT NULL,
    total_paise       BIGINT NOT NULL,
    settlement_mode   VARCHAR(40) NOT NULL,
    auth_method       VARCHAR(30) NOT NULL,
    status            VARCHAR(30) NOT NULL DEFAULT 'CAPTURED',
    provisional_offline BOOLEAN NOT NULL DEFAULT FALSE,
    offline_overrun   BOOLEAN NOT NULL DEFAULT FALSE,
    prev_order_hash   VARCHAR(64) NOT NULL,
    hash_chain_digest VARCHAR(64) NOT NULL,
    batch_id          UUID,
    ordered_at        TIMESTAMPTZ NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_pos_order_society_time
    ON clubhouse.pos_orders (society_id, ordered_at DESC);
CREATE INDEX IF NOT EXISTS idx_clubhouse_pos_order_unbatched
    ON clubhouse.pos_orders (society_id, terminal_id, ordered_at)
    WHERE batch_id IS NULL;

CREATE TABLE IF NOT EXISTS clubhouse.pos_daily_batches (
    batch_id             UUID PRIMARY KEY,
    society_id           BIGINT NOT NULL,
    terminal_id          VARCHAR(60) NOT NULL,
    business_date        DATE NOT NULL,
    batch_seq            INTEGER NOT NULL,
    order_count          INTEGER NOT NULL,
    gross_paise          BIGINT NOT NULL,
    gst_paise            BIGINT NOT NULL,
    flat_tab_paise       BIGINT NOT NULL,
    wallet_paise         BIGINT NOT NULL,
    offline_overrun_count INTEGER NOT NULL,
    hash_chain_root      VARCHAR(64) NOT NULL,
    erp_status           VARCHAR(40) NOT NULL,
    erp_voucher_ref      VARCHAR(80) NOT NULL,
    closed_at            TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_clubhouse_pos_batch_society_closed
    ON clubhouse.pos_daily_batches (society_id, closed_at DESC);

CREATE TABLE IF NOT EXISTS clubhouse.society_holidays (
    society_id   BIGINT NOT NULL,
    holiday_date DATE NOT NULL,
    holiday_name VARCHAR(120) NOT NULL,
    PRIMARY KEY (society_id, holiday_date)
);

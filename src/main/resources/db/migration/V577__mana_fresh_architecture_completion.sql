-- =============================================================================
-- Migration: V550__mana_fresh_architecture_completion.sql
-- Description: Completes MANA Fresh hyperlocal grocery & commerce architecture:
--   - Vendor bank details & service zone mappings
--   - Typed Fresh category attributes, pricing modes & auto-delist expiry
--   - Multi-warehouse ProductStock, StockReservation (10m expiry), StockTransfer,
--     and 7-day Replenishment suggestions
--   - Subscription templates ("Weekly Essentials"), SubscriptionPause & skip-next
--   - Daily VendorPicklist & TSP DeliveryRoute manifests
--   - Substitution rules/offers (15-min push approval), photo-evidence refunds,
--     and delivery attempt SLA logs
--   - City -> Zone -> Sector -> Community hierarchy, polygons & zone fee rules
--   - Weekly vendor settlement 1P/3P/Hybrid & penalty/returns breakdown
-- =============================================================================

-- 1. Vendor bank details & service zone mapping
ALTER TABLE vms_vendor_commerce_profile
    ADD COLUMN IF NOT EXISTS bank_account_number VARCHAR(64),
    ADD COLUMN IF NOT EXISTS bank_ifsc VARCHAR(20),
    ADD COLUMN IF NOT EXISTS bank_account_holder VARCHAR(150),
    ADD COLUMN IF NOT EXISTS bank_name VARCHAR(120);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_vendor_service_zone (
    id              BIGSERIAL PRIMARY KEY,
    vms_vendor_id   BIGINT NOT NULL REFERENCES manacommunity.vms_vendors(id) ON DELETE CASCADE,
    service_zone_id BIGINT NOT NULL REFERENCES manacommunity.fresh_service_zone(id) ON DELETE CASCADE,
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_fresh_vendor_service_zone UNIQUE (vms_vendor_id, service_zone_id)
);

-- 2. Typed Fresh category & pricing metadata + expiry auto-delist
ALTER TABLE manacommunity.fresh_product_catalog_profile
    ADD COLUMN IF NOT EXISTS fresh_category VARCHAR(40),
    ADD COLUMN IF NOT EXISTS pricing_mode VARCHAR(40) NOT NULL DEFAULT 'PER_KG',
    ADD COLUMN IF NOT EXISTS expiry_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS auto_delisted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS cut_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS weight_variance_grams INT,
    ADD COLUMN IF NOT EXISTS slaughter_date DATE,
    ADD COLUMN IF NOT EXISTS is_fresh_never_frozen BOOLEAN DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS grade_type VARCHAR(20),
    ADD COLUMN IF NOT EXISTS sourcing VARCHAR(40),
    ADD COLUMN IF NOT EXISTS cut_style VARCHAR(40),
    ADD COLUMN IF NOT EXISTS prepared_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS use_by_hours INT,
    ADD COLUMN IF NOT EXISTS fermentation_hours INT,
    ADD COLUMN IF NOT EXISTS best_before_hours INT;

ALTER TABLE fresh_product
    ADD COLUMN IF NOT EXISTS fresh_category VARCHAR(40),
    ADD COLUMN IF NOT EXISTS pricing_mode VARCHAR(40) NOT NULL DEFAULT 'PER_KG',
    ADD COLUMN IF NOT EXISTS expiry_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS auto_delisted BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_fresh_profile_expiry
    ON manacommunity.fresh_product_catalog_profile(expiry_at, auto_delisted);

-- 3. Multi-city, Sector tier, Polygon & Zone Delivery Config + Coordinates
ALTER TABLE manacommunity.fresh_city
    ADD COLUMN IF NOT EXISTS operating_hours VARCHAR(60) NOT NULL DEFAULT '06:00-23:00',
    ADD COLUMN IF NOT EXISTS default_cutoff_time TIME NOT NULL DEFAULT '22:00:00',
    ADD COLUMN IF NOT EXISTS allowed_payment_methods VARCHAR(255) NOT NULL DEFAULT 'WALLET,UPI,CARD,COD';

ALTER TABLE manacommunity.fresh_service_zone
    ADD COLUMN IF NOT EXISTS polygon TEXT,
    ADD COLUMN IF NOT EXISTS min_order_amount NUMERIC(10,2) NOT NULL DEFAULT 99.00,
    ADD COLUMN IF NOT EXISTS delivery_fee NUMERIC(10,2) NOT NULL DEFAULT 25.00,
    ADD COLUMN IF NOT EXISTS free_delivery_above NUMERIC(10,2) NOT NULL DEFAULT 499.00,
    ADD COLUMN IF NOT EXISTS estimated_delivery_minutes INT NOT NULL DEFAULT 45;

CREATE TABLE IF NOT EXISTS manacommunity.fresh_sector (
    id          BIGSERIAL PRIMARY KEY,
    city_id     BIGINT NOT NULL REFERENCES manacommunity.fresh_city(id) ON DELETE CASCADE,
    zone_id     BIGINT NOT NULL REFERENCES manacommunity.fresh_service_zone(id) ON DELETE CASCADE,
    name        VARCHAR(120) NOT NULL,
    code        VARCHAR(60) NOT NULL,
    is_active   BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_fresh_sector_zone_code UNIQUE (zone_id, code)
);
CREATE INDEX IF NOT EXISTS idx_fresh_sector_zone ON manacommunity.fresh_sector(zone_id);

ALTER TABLE manacommunity.community
    ADD COLUMN IF NOT EXISTS sector_id BIGINT REFERENCES manacommunity.fresh_sector(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;

ALTER TABLE manacommunity.fresh_fulfilment_location
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;

-- 4. Multi-warehouse ProductStock, StockReservation (10m timeout), StockTransfer & Replenishment
CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_stock (
    id                BIGSERIAL PRIMARY KEY,
    sku_id            VARCHAR(80) NOT NULL,
    vendor_product_id BIGINT REFERENCES manacommunity.vendor_product(id) ON DELETE CASCADE,
    location_id       BIGINT NOT NULL REFERENCES manacommunity.fresh_fulfilment_location(id) ON DELETE CASCADE,
    available_qty     NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    reserved_qty      NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    damaged_qty       NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    expiry_at         TIMESTAMPTZ,
    version           BIGINT NOT NULL DEFAULT 0,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_fresh_product_stock_sku_loc UNIQUE (sku_id, location_id)
);

ALTER TABLE manacommunity.fresh_product_stock
    ADD COLUMN IF NOT EXISTS sku_id VARCHAR(80),
    ADD COLUMN IF NOT EXISTS location_id BIGINT,
    ADD COLUMN IF NOT EXISTS available_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    ADD COLUMN IF NOT EXISTS reserved_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    ADD COLUMN IF NOT EXISTS damaged_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    ADD COLUMN IF NOT EXISTS expiry_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_fps_sku ON manacommunity.fresh_product_stock(sku_id);
CREATE INDEX IF NOT EXISTS idx_fps_loc ON manacommunity.fresh_product_stock(location_id);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_stock_reservation (
    id                BIGSERIAL PRIMARY KEY,
    reservation_token VARCHAR(80) NOT NULL UNIQUE,
    order_id          BIGINT,
    user_id           BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    sku_id            VARCHAR(80) NOT NULL,
    location_id       BIGINT NOT NULL REFERENCES manacommunity.fresh_fulfilment_location(id),
    quantity          NUMERIC(12,3) NOT NULL,
    status            VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    expires_at        TIMESTAMPTZ NOT NULL,
    released_at       TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_fsr_status_expiry ON manacommunity.fresh_stock_reservation(status, expires_at);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_stock_transfer (
    id                      BIGSERIAL PRIMARY KEY,
    transfer_ref            VARCHAR(60) NOT NULL UNIQUE,
    sku_id                  VARCHAR(80) NOT NULL,
    vendor_product_id       BIGINT REFERENCES manacommunity.vendor_product(id),
    source_location_id      BIGINT NOT NULL REFERENCES manacommunity.fresh_fulfilment_location(id),
    destination_location_id BIGINT NOT NULL REFERENCES manacommunity.fresh_fulfilment_location(id),
    quantity                NUMERIC(12,3) NOT NULL,
    status                  VARCHAR(30) NOT NULL DEFAULT 'REQUESTED',
    requested_by            BIGINT,
    notes                   TEXT,
    completed_at            TIMESTAMPTZ,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_replenishment_suggestion (
    id                BIGSERIAL PRIMARY KEY,
    community_id      BIGINT REFERENCES manacommunity.community(id),
    location_id       BIGINT REFERENCES manacommunity.fresh_fulfilment_location(id),
    sku_id            VARCHAR(80) NOT NULL,
    vendor_product_id BIGINT REFERENCES manacommunity.vendor_product(id),
    trailing_7d_qty   NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    reorder_point_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    current_stock_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    suggested_order_qty NUMERIC(12,3) NOT NULL DEFAULT 0.000,
    status            VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    calculated_for_date DATE NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 5. Subscription Templates, Pause Log & DailyBasket Extensions
CREATE TABLE IF NOT EXISTS fresh_subscription_template (
    id            BIGSERIAL PRIMARY KEY,
    template_code VARCHAR(60) NOT NULL UNIQUE,
    title         VARCHAR(150) NOT NULL,
    description   TEXT,
    price         NUMERIC(10,2) NOT NULL,
    frequency     VARCHAR(30) NOT NULL DEFAULT 'WEEKLY',
    items_json    TEXT NOT NULL,
    community_id  BIGINT,
    is_active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO fresh_subscription_template (template_code, title, description, price, frequency, items_json, is_active)
VALUES
    ('WEEKLY-ESSENTIALS-499', 'Weekly Essentials ₹499', 'Curated weekly staples: Onions 1kg, Tomatoes 500g, Potatoes 1kg, Coriander & Curry Leaves', 499.00, 'WEEKLY', '[{"sku":"VEG-ONION-1KG","name":"Red Onions","qty":1,"unit":"kg"},{"sku":"VEG-TOMATO-500G","name":"Fresh Tomatoes","qty":0.5,"unit":"kg"},{"sku":"VEG-POTATO-1KG","name":"Farm Potatoes","qty":1,"unit":"kg"}]', TRUE),
    ('PROTEIN-FRESH-899', 'Fresh Cut & Batter Pack ₹899', 'Weekly high-protein fresh cuts and stone-ground idli/dosa batter', 899.00, 'WEEKLY', '[{"sku":"BAT-IDLI-1L","name":"Traditional Idli/Dosa Batter","qty":2,"unit":"L"},{"sku":"CUT-SALAD-300G","name":"Ready Cut Salad Bowl","qty":2,"unit":"pack"}]', TRUE)
ON CONFLICT (template_code) DO NOTHING;

ALTER TABLE daily_basket
    ADD COLUMN IF NOT EXISTS skip_next_date DATE,
    ADD COLUMN IF NOT EXISTS prepaid_end_date DATE,
    ADD COLUMN IF NOT EXISTS paused_credit_days INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS subscription_template_id BIGINT,
    ADD COLUMN IF NOT EXISTS frequency VARCHAR(30) NOT NULL DEFAULT 'DAILY';

CREATE TABLE IF NOT EXISTS fresh_subscription_pause (
    id            BIGSERIAL PRIMARY KEY,
    basket_id     BIGINT NOT NULL REFERENCES daily_basket(id) ON DELETE CASCADE,
    user_id       BIGINT NOT NULL,
    pause_from    DATE NOT NULL,
    pause_until   DATE NOT NULL,
    reason        VARCHAR(255),
    extended_days INT NOT NULL DEFAULT 0,
    status        VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE fresh_subscription_pause
    ADD COLUMN IF NOT EXISTS basket_id BIGINT,
    ADD COLUMN IF NOT EXISTS user_id BIGINT,
    ADD COLUMN IF NOT EXISTS pause_until DATE,
    ADD COLUMN IF NOT EXISTS extended_days INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_fsp_basket_dates ON fresh_subscription_pause(basket_id, pause_from, pause_until);

-- 6. Daily Manifests (VendorPicklist & DeliveryRoute)
CREATE TABLE IF NOT EXISTS manacommunity.fresh_vendor_picklist (
    id                BIGSERIAL PRIMARY KEY,
    picklist_ref      VARCHAR(80) NOT NULL UNIQUE,
    vendor_id         BIGINT NOT NULL REFERENCES manacommunity.vms_vendors(id),
    manifest_date     DATE NOT NULL,
    total_orders      INT NOT NULL DEFAULT 0,
    total_items       INT NOT NULL DEFAULT 0,
    items_json        TEXT NOT NULL,
    whatsapp_payload  TEXT,
    whatsapp_sent_at  TIMESTAMPTZ,
    pdf_content       TEXT,
    status            VARCHAR(30) NOT NULL DEFAULT 'GENERATED',
    ops_editable_until TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_fresh_picklist_vendor_date UNIQUE (vendor_id, manifest_date)
);

ALTER TABLE manacommunity.fresh_vendor_picklist
    ADD COLUMN IF NOT EXISTS picklist_ref VARCHAR(80),
    ADD COLUMN IF NOT EXISTS manifest_date DATE,
    ADD COLUMN IF NOT EXISTS total_orders INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS total_items INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS items_json TEXT,
    ADD COLUMN IF NOT EXISTS whatsapp_payload TEXT,
    ADD COLUMN IF NOT EXISTS whatsapp_sent_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS pdf_content TEXT,
    ADD COLUMN IF NOT EXISTS ops_editable_until TIMESTAMPTZ;

CREATE TABLE IF NOT EXISTS manacommunity.fresh_delivery_route (
    id                  BIGSERIAL PRIMARY KEY,
    route_ref           VARCHAR(80) NOT NULL UNIQUE,
    community_id        BIGINT REFERENCES manacommunity.community(id),
    runner_user_id      BIGINT REFERENCES manacommunity.app_user(id),
    runner_name         VARCHAR(120),
    manifest_date       DATE NOT NULL,
    slot_label          VARCHAR(80),
    total_stops         INT NOT NULL DEFAULT 0,
    cod_cash_to_collect NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    route_stops_json    TEXT NOT NULL,
    status              VARCHAR(30) NOT NULL DEFAULT 'GENERATED',
    ops_editable_until  TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE manacommunity.fresh_delivery_route
    ADD COLUMN IF NOT EXISTS route_ref VARCHAR(80),
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS runner_user_id BIGINT,
    ADD COLUMN IF NOT EXISTS runner_name VARCHAR(120),
    ADD COLUMN IF NOT EXISTS manifest_date DATE,
    ADD COLUMN IF NOT EXISTS slot_label VARCHAR(80),
    ADD COLUMN IF NOT EXISTS total_stops INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cod_cash_to_collect NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS route_stops_json TEXT,
    ADD COLUMN IF NOT EXISTS ops_editable_until TIMESTAMPTZ;

-- 7. Product Substitution Rules & Live Customer Approval Offers + Delivery Attempts + Photo Refunds
ALTER TABLE product_substitute
    ADD COLUMN IF NOT EXISTS original_sku VARCHAR(80),
    ADD COLUMN IF NOT EXISTS substitute_sku VARCHAR(80),
    ADD COLUMN IF NOT EXISTS price_adjustment NUMERIC(10,2) DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS auto_approve BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS category VARCHAR(80);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_substitution_offer (
    id                  BIGSERIAL PRIMARY KEY,
    offer_ref           VARCHAR(80) NOT NULL UNIQUE,
    order_id            BIGINT NOT NULL REFERENCES manacommunity.commerce_order(id) ON DELETE CASCADE,
    fulfilment_item_id  BIGINT REFERENCES manacommunity.fresh_fulfilment_item(id),
    resident_user_id    BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    original_sku        VARCHAR(80) NOT NULL,
    original_name       VARCHAR(200),
    substitute_sku      VARCHAR(80) NOT NULL,
    substitute_name     VARCHAR(200),
    price_adjustment    NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    status              VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    notification_message TEXT,
    expires_at          TIMESTAMPTZ NOT NULL,
    responded_at        TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_fso_status_expiry ON manacommunity.fresh_substitution_offer(status, expires_at);

ALTER TABLE order_refund
    ADD COLUMN IF NOT EXISTS photo_evidence_url VARCHAR(500),
    ADD COLUMN IF NOT EXISTS refund_channel VARCHAR(40),
    ADD COLUMN IF NOT EXISTS sla_days INT;

CREATE TABLE IF NOT EXISTS manacommunity.fresh_delivery_attempt_log (
    id                   BIGSERIAL PRIMARY KEY,
    order_id             BIGINT NOT NULL REFERENCES manacommunity.commerce_order(id) ON DELETE CASCADE,
    fulfilment_group_id  BIGINT REFERENCES manacommunity.fresh_fulfilment_group(id),
    is_perishable        BOOLEAN NOT NULL DEFAULT FALSE,
    call_attempts        INT NOT NULL DEFAULT 0,
    door_wait_minutes    INT NOT NULL DEFAULT 0,
    status               VARCHAR(40) NOT NULL DEFAULT 'IN_PROGRESS',
    failure_reason       VARCHAR(255),
    failed_at            TIMESTAMPTZ,
    next_retry_at        TIMESTAMPTZ,
    auto_refund_triggered BOOLEAN NOT NULL DEFAULT FALSE,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 8. Settlement model alignment (1P/3P/Hybrid, Returns & Penalties)
ALTER TABLE manacommunity.fresh_vendor_settlement
    ADD COLUMN IF NOT EXISTS business_model VARCHAR(40) DEFAULT 'MARKETPLACE',
    ADD COLUMN IF NOT EXISTS returns_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS penalties_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS one_p_margin_amount NUMERIC(14,2) NOT NULL DEFAULT 0.00;

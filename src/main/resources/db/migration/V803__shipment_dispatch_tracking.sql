-- V803: Delivery & Seller Dispatch chain-of-custody tables
-- Aligns /api/v1/shipments/* and /api/v1/express-delivery/batches/verify
-- across Vendor Portal, Operations Parcel Desk, Resident Orders, and Mobile apps.

CREATE TABLE IF NOT EXISTS manacommunity.shipment_batch (
    id                      BIGSERIAL PRIMARY KEY,
    batch_id                VARCHAR(64) NOT NULL UNIQUE,
    manifest_code           VARCHAR(64) NOT NULL UNIQUE,
    community_id            BIGINT NOT NULL,
    vendor_id               BIGINT NOT NULL,
    vendor_name             VARCHAR(200) NOT NULL,
    route_label             VARCHAR(200) NOT NULL,
    carrier_code            VARCHAR(40),
    carrier_name            VARCHAR(120) NOT NULL,
    required_count          INTEGER NOT NULL DEFAULT 0,
    scanned_count           INTEGER NOT NULL DEFAULT 0,
    exception_count         INTEGER NOT NULL DEFAULT 0,
    total_cod_amount        NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    status                  VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    pickup_agent_name       VARCHAR(160),
    pickup_agent_device_id  VARCHAR(120),
    handover_notes          VARCHAR(500),
    handed_over_at          TIMESTAMP,
    manifest_document_url   VARCHAR(500),
    idempotency_key         VARCHAR(120) UNIQUE,
    handover_idempotency_key VARCHAR(120) UNIQUE,
    created_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_shipment_batch_comm_vendor
    ON manacommunity.shipment_batch (community_id, vendor_id);

CREATE TABLE IF NOT EXISTS manacommunity.shipment (
    id                      BIGSERIAL PRIMARY KEY,
    shipment_id             VARCHAR(64) NOT NULL UNIQUE,
    order_id                VARCHAR(64) NOT NULL,
    order_number            VARCHAR(64) NOT NULL,
    suborder_id             VARCHAR(64),
    market_order_id         BIGINT,
    community_id            BIGINT NOT NULL,
    vendor_id               BIGINT NOT NULL,
    vendor_name             VARCHAR(200) NOT NULL,
    buyer_user_id           BIGINT,
    field_assignee_user_id  BIGINT,
    route_id                VARCHAR(64),
    batch_id                VARCHAR(64),
    identity_mode           VARCHAR(32) NOT NULL DEFAULT 'MANA_INTERNAL',
    carrier_code            VARCHAR(40),
    carrier_name            VARCHAR(120),
    awb_number              VARCHAR(80),
    package_qr_token        VARCHAR(120) NOT NULL UNIQUE,
    package_short_code      VARCHAR(40) NOT NULL,
    pairing_state           VARCHAR(32) NOT NULL DEFAULT 'UNPAIRED',
    status                  VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED',
    order_status            VARCHAR(32) NOT NULL DEFAULT 'CONFIRMED',
    sla_deadline            TIMESTAMP NOT NULL,
    destination_type        VARCHAR(32) NOT NULL DEFAULT 'COMMUNITY_GATE',
    recipient_name          VARCHAR(160) NOT NULL,
    recipient_flat          VARCHAR(64) NOT NULL,
    recipient_phone         VARCHAR(32),
    delivery_window         VARCHAR(120),
    payment_mode            VARCHAR(24) NOT NULL DEFAULT 'PREPAID',
    cod_amount              NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    is_perishable           BOOLEAN NOT NULL DEFAULT FALSE,
    cold_chain_verified     BOOLEAN NOT NULL DEFAULT FALSE,
    shelf_number            VARCHAR(40),
    stock_flagged_reason    VARCHAR(500),
    failure_reason          VARCHAR(500),
    attempt_count           INTEGER NOT NULL DEFAULT 0,
    load_state              VARCHAR(24) NOT NULL DEFAULT 'EXPECTED',
    loaded_at               TIMESTAMP,
    delivered_at            TIMESTAMP,
    proof_photo_uri         VARCHAR(500),
    recipient_relation      VARCHAR(32),
    cod_collected_amount    NUMERIC(12, 2),
    return_condition        VARCHAR(32),
    return_notes            VARCHAR(500),
    items_json              TEXT NOT NULL DEFAULT '[]',
    documents_json          TEXT NOT NULL DEFAULT '[]',
    created_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_shipment_vendor_comm
    ON manacommunity.shipment (community_id, vendor_id);
CREATE INDEX IF NOT EXISTS idx_shipment_order_id
    ON manacommunity.shipment (order_id);
CREATE INDEX IF NOT EXISTS idx_shipment_market_order_id
    ON manacommunity.shipment (market_order_id);
CREATE INDEX IF NOT EXISTS idx_shipment_batch_id
    ON manacommunity.shipment (batch_id);
CREATE INDEX IF NOT EXISTS idx_shipment_field_user
    ON manacommunity.shipment (community_id, field_assignee_user_id);

CREATE TABLE IF NOT EXISTS manacommunity.shipment_scan_event (
    id                      BIGSERIAL PRIMARY KEY,
    event_uid               VARCHAR(64) NOT NULL UNIQUE,
    shipment_pk_id          BIGINT NOT NULL REFERENCES manacommunity.shipment(id) ON DELETE CASCADE,
    shipment_id             VARCHAR(64) NOT NULL,
    status                  VARCHAR(32) NOT NULL,
    label                   VARCHAR(160) NOT NULL,
    actor_role              VARCHAR(24) NOT NULL,
    actor_user_id           BIGINT,
    actor_name              VARCHAR(160),
    scanner_mode            VARCHAR(32),
    location_label          VARCHAR(160),
    occurred_at             TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    note                    VARCHAR(500),
    is_staff_only           BOOLEAN NOT NULL DEFAULT FALSE,
    idempotency_key         VARCHAR(120) UNIQUE
);

CREATE INDEX IF NOT EXISTS idx_shipment_scan_event_ship
    ON manacommunity.shipment_scan_event (shipment_pk_id, occurred_at);

-- V558: Vendor picklist and delivery route manifests for MANA Fresh.

-- Vendor picklist: daily pack list per vendor × location × date
CREATE TABLE IF NOT EXISTS fresh_vendor_picklist (
    id                     BIGSERIAL   PRIMARY KEY,
    vendor_id              BIGINT      NOT NULL,
    fulfilment_location_id BIGINT,
    delivery_date          DATE        NOT NULL,
    status                 VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    released_at            TIMESTAMPTZ,
    acknowledged_at        TIMESTAMPTZ,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fvpl_vendor_location_date UNIQUE (vendor_id, fulfilment_location_id, delivery_date),
    CONSTRAINT chk_fvpl_status CHECK (status IN ('DRAFT','RELEASED','ACKNOWLEDGED'))
);

CREATE INDEX IF NOT EXISTS idx_fvpl_vendor   ON fresh_vendor_picklist (vendor_id);
CREATE INDEX IF NOT EXISTS idx_fvpl_date     ON fresh_vendor_picklist (delivery_date);
CREATE INDEX IF NOT EXISTS idx_fvpl_location ON fresh_vendor_picklist (fulfilment_location_id);

-- Picklist items
CREATE TABLE IF NOT EXISTS fresh_picklist_item (
    id                 BIGSERIAL      PRIMARY KEY,
    picklist_id        BIGINT         NOT NULL REFERENCES fresh_vendor_picklist(id),
    vendor_product_id  BIGINT         NOT NULL,
    required_qty       NUMERIC(10,3)  NOT NULL,
    packed_qty         NUMERIC(10,3)  NOT NULL DEFAULT 0,
    unit_of_measure    VARCHAR(20)    NOT NULL DEFAULT 'KG',

    CONSTRAINT chk_fpli_qty CHECK (required_qty > 0 AND packed_qty >= 0)
);

CREATE INDEX IF NOT EXISTS idx_fpli_picklist ON fresh_picklist_item (picklist_id);

-- Delivery agent route / run sheet
CREATE TABLE IF NOT EXISTS fresh_delivery_route (
    id                     BIGSERIAL   PRIMARY KEY,
    fulfilment_location_id BIGINT,
    delivery_date          DATE        NOT NULL,
    agent_user_id          BIGINT      NOT NULL,
    estimated_stops        INT,
    completed_stops        INT         NOT NULL DEFAULT 0,
    status                 VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    started_at             TIMESTAMPTZ,
    completed_at           TIMESTAMPTZ,
    notes                  TEXT,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT chk_fdr_status CHECK (status IN ('PENDING','IN_PROGRESS','COMPLETED','CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_fdr_date     ON fresh_delivery_route (delivery_date);
CREATE INDEX IF NOT EXISTS idx_fdr_agent    ON fresh_delivery_route (agent_user_id);
CREATE INDEX IF NOT EXISTS idx_fdr_location ON fresh_delivery_route (fulfilment_location_id);

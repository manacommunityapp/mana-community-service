-- V553: Add FreshProductStock snapshot for overselling prevention.
-- One row per (vendor_product, fulfilment_location); row-level locking via
-- SELECT ... FOR UPDATE protects the reserve/release path from concurrent over-commit.

CREATE TABLE IF NOT EXISTS fresh_product_stock (
    id                     BIGSERIAL PRIMARY KEY,
    vendor_product_id      BIGINT        NOT NULL,
    fulfilment_location_id BIGINT,
    on_hand_qty            NUMERIC(12,3) NOT NULL DEFAULT 0,
    reserved_qty           NUMERIC(12,3) NOT NULL DEFAULT 0,
    unit_of_measure        VARCHAR(20)   NOT NULL DEFAULT 'KG',
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fps_product_location
        UNIQUE (vendor_product_id, fulfilment_location_id),
    CONSTRAINT chk_fps_on_hand_qty    CHECK (on_hand_qty   >= 0),
    CONSTRAINT chk_fps_reserved_qty   CHECK (reserved_qty  >= 0),
    CONSTRAINT chk_fps_reserved_lte   CHECK (reserved_qty  <= on_hand_qty)
);

CREATE INDEX IF NOT EXISTS idx_fps_product   ON fresh_product_stock (vendor_product_id);
CREATE INDEX IF NOT EXISTS idx_fps_location  ON fresh_product_stock (fulfilment_location_id);

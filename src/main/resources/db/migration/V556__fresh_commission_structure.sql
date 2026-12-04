-- V556: Vendor commission structure for MANA Fresh.
-- One row per (vendor, categoryTag); NULL categoryTag is the vendor-level default.

CREATE TABLE IF NOT EXISTS fresh_commission_structure (
    id               BIGSERIAL      PRIMARY KEY,
    vms_vendor_id    BIGINT         NOT NULL,
    category_tag     VARCHAR(100),
    commission_rate  NUMERIC(5,2)   NOT NULL,
    contract_start   DATE           NOT NULL,
    contract_end     DATE,
    is_active        BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fcs_vendor_category UNIQUE (vms_vendor_id, category_tag),
    CONSTRAINT chk_fcs_rate           CHECK  (commission_rate >= 0 AND commission_rate <= 100),
    CONSTRAINT chk_fcs_dates          CHECK  (contract_end IS NULL OR contract_end >= contract_start)
);

CREATE INDEX IF NOT EXISTS idx_fcs_vendor   ON fresh_commission_structure (vms_vendor_id);
CREATE INDEX IF NOT EXISTS idx_fcs_category ON fresh_commission_structure (category_tag);

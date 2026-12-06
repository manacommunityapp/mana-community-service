-- A society's standing instruction to raise maintenance invoices every month.
CREATE TABLE IF NOT EXISTS maintenance_billing_schedule (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL UNIQUE,
    day_of_month INTEGER NOT NULL,
    maintenance_per_sqft NUMERIC(12,2) NOT NULL DEFAULT 0,
    flat_rate NUMERIC(12,2) NOT NULL DEFAULT 0,
    sinking_fund NUMERIC(12,2) NOT NULL DEFAULT 0,
    water_charges NUMERIC(12,2) NOT NULL DEFAULT 0,
    parking_charges NUMERIC(12,2) NOT NULL DEFAULT 0,
    apply_gst BOOLEAN NOT NULL DEFAULT TRUE,
    due_days INTEGER NOT NULL DEFAULT 15,
    include_vacant_flats BOOLEAN NOT NULL DEFAULT FALSE,
    vacant_flats_payer_email VARCHAR(120),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    last_billed_period VARCHAR(7),
    last_error VARCHAR(500),
    updated_by BIGINT,
    updated_at TIMESTAMP NOT NULL
);

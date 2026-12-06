-- Bills that go out on their own every month.
CREATE TABLE IF NOT EXISTS recurring_billing_plan (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    rate_per_sqft NUMERIC(12,4) NOT NULL DEFAULT 0,
    flat_rate NUMERIC(12,2) NOT NULL DEFAULT 0,
    sinking_fund NUMERIC(12,2) NOT NULL DEFAULT 0,
    water_charges NUMERIC(12,2) NOT NULL DEFAULT 0,
    parking_charges NUMERIC(12,2) NOT NULL DEFAULT 0,
    apply_gst BOOLEAN NOT NULL DEFAULT FALSE,
    due_days INT NOT NULL DEFAULT 15,
    billing_day INT NOT NULL DEFAULT 1,
    include_vacant BOOLEAN NOT NULL DEFAULT FALSE,
    tower VARCHAR(40),
    occupancy VARCHAR(10),
    reference VARCHAR(80),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_run_period VARCHAR(7),
    last_run_at TIMESTAMP,
    last_run_note VARCHAR(300),
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_recurring_billing_plan_scope ON recurring_billing_plan (community_id, active);

-- Deposits held for flats and handed back later.
CREATE TABLE IF NOT EXISTS society_deposit (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    flat_number VARCHAR(30) NOT NULL,
    resident_id BIGINT,
    payer_name VARCHAR(150),
    kind VARCHAR(30) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    received_on DATE NOT NULL,
    pay_mode VARCHAR(20),
    reference VARCHAR(80),
    status VARCHAR(10) NOT NULL,
    deductions NUMERIC(12,2) NOT NULL DEFAULT 0,
    deduction_reason VARCHAR(300),
    refunded_amount NUMERIC(12,2),
    refunded_on DATE,
    refund_mode VARCHAR(20),
    notes VARCHAR(300),
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_society_deposit_scope ON society_deposit (community_id, status, received_on);

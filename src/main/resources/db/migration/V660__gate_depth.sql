-- Recurring guest invites whose entry code changes every day.
ALTER TABLE guest_entry_pass ADD COLUMN IF NOT EXISTS recurring BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE guest_entry_pass ADD COLUMN IF NOT EXISTS daily_seed VARCHAR(64);

-- Goods carried in or out through the gate.
CREATE TABLE IF NOT EXISTS material_gate_pass (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    requested_by BIGINT NOT NULL,
    requested_by_name VARCHAR(150),
    flat_number VARCHAR(40),
    direction VARCHAR(10) NOT NULL,
    description VARCHAR(500) NOT NULL,
    items VARCHAR(2000),
    vehicle_number VARCHAR(20),
    carrier_name VARCHAR(150),
    carrier_phone VARCHAR(30),
    expected_date DATE NOT NULL,
    pass_code VARCHAR(12) NOT NULL,
    status VARCHAR(20) NOT NULL,
    decided_by VARCHAR(150),
    decided_at TIMESTAMP,
    decision_note VARCHAR(300),
    cleared_by VARCHAR(150),
    cleared_at TIMESTAMP,
    gate VARCHAR(100),
    clearance_note VARCHAR(300),
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_material_gate_pass_code ON material_gate_pass (community_id, pass_code);
CREATE INDEX IF NOT EXISTS idx_material_gate_pass_scope ON material_gate_pass (community_id, status, expected_date);

-- Tankers, diesel, garbage and other service vehicles passing the gate.
CREATE TABLE IF NOT EXISTS utility_vehicle_entry (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    vehicle_type VARCHAR(30) NOT NULL,
    vehicle_number VARCHAR(20) NOT NULL,
    driver_name VARCHAR(150),
    driver_phone VARCHAR(30),
    supplier VARCHAR(150),
    quantity NUMERIC(12,2),
    unit VARCHAR(20),
    notes VARCHAR(300),
    gate VARCHAR(100),
    entered_at TIMESTAMP NOT NULL,
    exited_at TIMESTAMP,
    logged_by VARCHAR(150),
    exit_logged_by VARCHAR(150)
);
CREATE INDEX IF NOT EXISTS idx_utility_vehicle_entry_scope ON utility_vehicle_entry (community_id, entered_at);

-- A checkpoint's printed QR or NFC payload identifies it within one society.
CREATE UNIQUE INDEX IF NOT EXISTS uq_patrol_checkpoint_qr ON patrol_checkpoint (community_id, qr_code) WHERE qr_code IS NOT NULL;

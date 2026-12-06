-- Backing tables for screens that previously called endpoints which did not exist.
ALTER TABLE vehicle_stickers ADD COLUMN IF NOT EXISTS status VARCHAR(20);
ALTER TABLE vehicle_stickers ADD COLUMN IF NOT EXISTS color VARCHAR(40);
ALTER TABLE vehicle_stickers ADD COLUMN IF NOT EXISTS issued_date DATE;
ALTER TABLE vehicle_stickers ADD COLUMN IF NOT EXISTS expiry_date DATE;
UPDATE vehicle_stickers SET status = CASE WHEN active THEN 'ACTIVE' ELSE 'EXPIRED' END WHERE status IS NULL;

CREATE TABLE IF NOT EXISTS guest_entry_pass (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    resident_name VARCHAR(150),
    flat_number VARCHAR(40),
    guest_name VARCHAR(150) NOT NULL,
    guest_phone VARCHAR(30),
    valid_from TIMESTAMP NOT NULL,
    valid_until TIMESTAMP NOT NULL,
    max_entries INT NOT NULL,
    used_entries INT NOT NULL,
    purpose VARCHAR(300),
    pass_code VARCHAR(20) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    version BIGINT
);
CREATE INDEX IF NOT EXISTS idx_guest_entry_pass_scope ON guest_entry_pass (community_id, resident_id);

CREATE TABLE IF NOT EXISTS guest_entry_scan (
    id BIGSERIAL PRIMARY KEY,
    pass_id BIGINT NOT NULL REFERENCES guest_entry_pass (id) ON DELETE CASCADE,
    scanned_at TIMESTAMP NOT NULL,
    scanned_by VARCHAR(150),
    gate VARCHAR(60)
);
CREATE INDEX IF NOT EXISTS idx_guest_entry_scan_pass ON guest_entry_scan (pass_id);

CREATE TABLE IF NOT EXISTS patrol_round (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    guard_id BIGINT NOT NULL,
    guard_name VARCHAR(150),
    route_name VARCHAR(150) NOT NULL,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    summary VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS idx_patrol_round_scope ON patrol_round (community_id, start_time);
CREATE INDEX IF NOT EXISTS idx_patrol_round_guard ON patrol_round (guard_id, status);

CREATE TABLE IF NOT EXISTS patrol_round_stop (
    id BIGSERIAL PRIMARY KEY,
    round_id BIGINT NOT NULL REFERENCES patrol_round (id) ON DELETE CASCADE,
    checkpoint_id BIGINT,
    checkpoint_name VARCHAR(150) NOT NULL,
    status VARCHAR(20) NOT NULL,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    notes VARCHAR(500),
    logged_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_patrol_round_stop_round ON patrol_round_stop (round_id);

CREATE TABLE IF NOT EXISTS appliance_contract (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    owner_user_id BIGINT NOT NULL,
    scope VARCHAR(20) NOT NULL,
    item_name VARCHAR(150) NOT NULL,
    brand VARCHAR(100),
    model VARCHAR(100),
    serial_number VARCHAR(100),
    category VARCHAR(30) NOT NULL,
    purchase_date DATE,
    warranty_expiry DATE,
    amc_start_date DATE,
    amc_expiry DATE,
    amc_vendor VARCHAR(150),
    amc_phone VARCHAR(30),
    amc_amount NUMERIC(12,2),
    notes VARCHAR(1000),
    flat_number VARCHAR(40),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_appliance_contract_scope ON appliance_contract (community_id, scope, owner_user_id);

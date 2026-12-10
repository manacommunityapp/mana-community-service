-- ============================================================================
-- V520: Multi-Site Polygon/Circle Geofencing, Kiosk Attestation & TimeGuard Stats
-- ============================================================================

CREATE TABLE IF NOT EXISTS hr_attendance_zone (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    zone_name VARCHAR(120) NOT NULL,
    zone_type VARCHAR(20) NOT NULL DEFAULT 'CIRCLE', -- CIRCLE | POLYGON
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    radius_meters INT,
    polygon_vertices_json TEXT, -- JSON array of [lat, lng] pairs
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_hr_att_zone_org ON hr_attendance_zone(organization_id);
CREATE INDEX IF NOT EXISTS idx_hr_att_zone_comm ON hr_attendance_zone(community_id);

CREATE TABLE IF NOT EXISTS biometric_kiosk_device (
    id BIGSERIAL PRIMARY KEY,
    device_id VARCHAR(120) UNIQUE NOT NULL,
    community_id BIGINT NOT NULL,
    turnstile_identifier VARCHAR(100) NOT NULL,
    device_name VARCHAR(150) NOT NULL,
    hmac_secret VARCHAR(128) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    attested_by_user_id BIGINT,
    last_seen_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_bio_kiosk_comm ON biometric_kiosk_device(community_id);
CREATE INDEX IF NOT EXISTS idx_bio_kiosk_turnstile ON biometric_kiosk_device(turnstile_identifier);

ALTER TABLE hr_contractor_worker
    ADD COLUMN IF NOT EXISTS biometric_enrollment_id BIGINT,
    ADD COLUMN IF NOT EXISTS embedding_vector_b64 TEXT;

ALTER TABLE hr_timeguard_anomaly
    ADD COLUMN IF NOT EXISTS estimated_loss_amount NUMERIC(10, 2) DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;

ALTER TABLE hr_turnstile_offline_punch
    ADD COLUMN IF NOT EXISTS device_id VARCHAR(120),
    ADD COLUMN IF NOT EXISTS device_signature VARCHAR(128),
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;

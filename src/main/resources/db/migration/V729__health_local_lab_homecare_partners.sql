-- Local lab & home-care partner fulfilment: link HealthProvider to Partner app accounts,
-- store real society lab packages, home-care bookings, and collector details on lab bookings.

ALTER TABLE IF EXISTS manacommunity.health_provider
    ADD COLUMN IF NOT EXISTS app_user_id BIGINT,
    ADD COLUMN IF NOT EXISTS address VARCHAR(255),
    ADD COLUMN IF NOT EXISTS service_role VARCHAR(64),
    ADD COLUMN IF NOT EXISTS hourly_rate INTEGER,
    ADD COLUMN IF NOT EXISTS daily_rate INTEGER;

CREATE INDEX IF NOT EXISTS idx_health_provider_app_user
    ON manacommunity.health_provider(app_user_id);

ALTER TABLE IF EXISTS manacommunity.health_lab_home_collection
    ADD COLUMN IF NOT EXISTS provider_id BIGINT REFERENCES manacommunity.health_provider(id),
    ADD COLUMN IF NOT EXISTS phlebotomist_phone VARCHAR(50),
    ADD COLUMN IF NOT EXISTS price INTEGER;

CREATE INDEX IF NOT EXISTS idx_health_lab_col_provider
    ON manacommunity.health_lab_home_collection(provider_id, created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.health_lab_package (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL REFERENCES manacommunity.health_provider(id),
    name VARCHAR(255) NOT NULL,
    category VARCHAR(64) NOT NULL DEFAULT 'GENERAL',
    price INTEGER NOT NULL,
    original_price INTEGER,
    tests_included TEXT,
    test_count INTEGER NOT NULL DEFAULT 1,
    report_turnaround_hours INTEGER NOT NULL DEFAULT 24,
    fasting_required BOOLEAN NOT NULL DEFAULT FALSE,
    fasting_hours INTEGER,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE INDEX IF NOT EXISTS idx_health_lab_pkg_tenant_provider
    ON manacommunity.health_lab_package(tenant_id, provider_id, is_active);

CREATE TABLE IF NOT EXISTS manacommunity.health_homecare_booking (
    id BIGSERIAL PRIMARY KEY,
    booking_uuid UUID NOT NULL UNIQUE,
    tenant_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL REFERENCES manacommunity.health_provider(id),
    resident_user_id BIGINT NOT NULL,
    patient_name VARCHAR(255) NOT NULL,
    service_type VARCHAR(100) NOT NULL,
    shift_type VARCHAR(100) NOT NULL,
    service_date VARCHAR(40) NOT NULL,
    start_time VARCHAR(40) NOT NULL,
    address VARCHAR(500) NOT NULL,
    notes TEXT,
    fee INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(40) NOT NULL DEFAULT 'BOOKED',
    caregiver_name VARCHAR(255),
    caregiver_phone VARCHAR(50),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE INDEX IF NOT EXISTS idx_health_homecare_tenant_provider
    ON manacommunity.health_homecare_booking(tenant_id, provider_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_health_homecare_resident
    ON manacommunity.health_homecare_booking(tenant_id, resident_user_id, created_at DESC);

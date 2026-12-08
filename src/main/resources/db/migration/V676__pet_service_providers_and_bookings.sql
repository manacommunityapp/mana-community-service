-- V676: Pet service providers and resident service bookings

CREATE SCHEMA IF NOT EXISTS manacommunity;

CREATE TABLE IF NOT EXISTS manacommunity.pet_service_provider (
    id              BIGSERIAL     PRIMARY KEY,
    community_id    BIGINT        NULL REFERENCES manacommunity.community(id) ON DELETE CASCADE,
    name            VARCHAR(150)  NOT NULL,
    service_type    VARCHAR(40)   NOT NULL,
    description     TEXT,
    contact_number  VARCHAR(30)   NOT NULL,
    email           VARCHAR(150),
    clinic_address  VARCHAR(300),
    price_range     VARCHAR(80)   NOT NULL DEFAULT '₹500 - ₹1500',
    base_price      NUMERIC(10,2) NOT NULL DEFAULT 500.00,
    rating          NUMERIC(3,2)  NOT NULL DEFAULT 4.50,
    review_count    INTEGER       NOT NULL DEFAULT 0,
    photo_url       VARCHAR(500),
    is_verified     BOOLEAN       NOT NULL DEFAULT TRUE,
    is_available    BOOLEAN       NOT NULL DEFAULT TRUE,
    available_hours VARCHAR(120),
    created_at      TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_by      BIGINT,
    updated_by      BIGINT
);

CREATE INDEX IF NOT EXISTS idx_pet_srv_provider_community ON manacommunity.pet_service_provider(community_id, service_type);
CREATE INDEX IF NOT EXISTS idx_pet_srv_provider_available ON manacommunity.pet_service_provider(is_available, service_type);

CREATE TABLE IF NOT EXISTS manacommunity.pet_service_booking (
    id              BIGSERIAL     PRIMARY KEY,
    community_id    BIGINT        NOT NULL REFERENCES manacommunity.community(id) ON DELETE CASCADE,
    user_id         BIGINT        NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    provider_id     BIGINT        NOT NULL REFERENCES manacommunity.pet_service_provider(id) ON DELETE CASCADE,
    pet_id          BIGINT        NULL REFERENCES manacommunity.pet(id) ON DELETE SET NULL,
    pet_name        VARCHAR(120)  NOT NULL,
    service_type    VARCHAR(40)   NOT NULL,
    user_name       VARCHAR(150)  NOT NULL,
    user_phone      VARCHAR(30),
    tower           VARCHAR(50)   NOT NULL,
    flat_number     VARCHAR(50)   NOT NULL,
    booking_date    DATE          NOT NULL,
    time_slot       VARCHAR(60)   NOT NULL,
    notes           TEXT,
    status          VARCHAR(30)   NOT NULL DEFAULT 'CONFIRMED',
    amount          NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    created_at      TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_by      BIGINT,
    updated_by      BIGINT
);

CREATE INDEX IF NOT EXISTS idx_pet_srv_booking_user ON manacommunity.pet_service_booking(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_pet_srv_booking_comm ON manacommunity.pet_service_booking(community_id, booking_date);

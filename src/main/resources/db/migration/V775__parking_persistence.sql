-- Persistent storage for Parking reservations, marketplace, violations, whitelist, waitlist, swaps, and EV charger bookings

CREATE TABLE IF NOT EXISTS parking_slot_reservation (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT NOT NULL,
    slot_id         BIGINT REFERENCES parking_slot(id),
    user_id         BIGINT NOT NULL,
    flat_number     VARCHAR(40),
    vehicle_number  VARCHAR(30) NOT NULL,
    reserved_from   TIMESTAMPTZ NOT NULL,
    reserved_until  TIMESTAMPTZ NOT NULL,
    status          VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_slot_res_comm ON parking_slot_reservation(community_id, status);

CREATE TABLE IF NOT EXISTS parking_marketplace_listing (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT NOT NULL,
    spot_id         BIGINT,
    spot_number     VARCHAR(30) NOT NULL,
    level_name      VARCHAR(40) NOT NULL,
    spot_type       VARCHAR(20) NOT NULL DEFAULT 'CAR',
    has_ev_charger  BOOLEAN NOT NULL DEFAULT FALSE,
    owner_user_id   BIGINT NOT NULL,
    owner_name      VARCHAR(150) NOT NULL,
    owner_flat      VARCHAR(40) NOT NULL,
    start_date      DATE NOT NULL,
    end_date        DATE NOT NULL,
    pricing_type    VARCHAR(30) NOT NULL DEFAULT 'DAILY_RATE',
    rate_inr        NUMERIC(12,2) NOT NULL DEFAULT 0,
    status          VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_mkt_listing_comm ON parking_marketplace_listing(community_id, status);

CREATE TABLE IF NOT EXISTS parking_marketplace_booking (
    id               BIGSERIAL PRIMARY KEY,
    community_id     BIGINT NOT NULL,
    listing_id       BIGINT NOT NULL REFERENCES parking_marketplace_listing(id),
    spot_number      VARCHAR(30) NOT NULL,
    level_name       VARCHAR(40) NOT NULL,
    owner_flat       VARCHAR(40) NOT NULL,
    owner_name       VARCHAR(150) NOT NULL,
    borrower_user_id BIGINT NOT NULL,
    borrower_flat    VARCHAR(40) NOT NULL,
    borrower_name    VARCHAR(150) NOT NULL,
    vehicle_number   VARCHAR(30) NOT NULL,
    start_date       DATE NOT NULL,
    end_date         DATE NOT NULL,
    total_days       INTEGER NOT NULL DEFAULT 1,
    total_amount_inr NUMERIC(12,2) NOT NULL DEFAULT 0,
    status           VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    anpr_whitelisted BOOLEAN NOT NULL DEFAULT TRUE,
    booking_code     VARCHAR(40) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_mkt_booking_user ON parking_marketplace_booking(community_id, borrower_user_id);

CREATE TABLE IF NOT EXISTS parking_violation_record (
    id                       BIGSERIAL PRIMARY KEY,
    community_id             BIGINT NOT NULL,
    spot_number              VARCHAR(30),
    level_name               VARCHAR(40),
    bay_id                   BIGINT,
    offending_vehicle_number VARCHAR(30) NOT NULL,
    offender_user_id         BIGINT,
    offender_flat            VARCHAR(40),
    reporter_user_id         BIGINT NOT NULL,
    reporter_flat            VARCHAR(40),
    violation_type           VARCHAR(40) NOT NULL,
    severity                 VARCHAR(20) NOT NULL DEFAULT 'MODERATE',
    status                   VARCHAR(30) NOT NULL DEFAULT 'REPORTED',
    fine_amount_inr          NUMERIC(12,2) DEFAULT 0,
    remarks                  VARCHAR(500),
    image_url                VARCHAR(500),
    reported_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_violation_comm ON parking_violation_record(community_id, reported_at DESC);

CREATE TABLE IF NOT EXISTS parking_whitelist_entry (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT NOT NULL,
    user_id         BIGINT NOT NULL,
    vehicle_number  VARCHAR(30) NOT NULL,
    owner_name      VARCHAR(150),
    flat_number     VARCHAR(40),
    vehicle_type    VARCHAR(30) NOT NULL DEFAULT 'CAR',
    valid_until     TIMESTAMPTZ,
    status          VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_whitelist_comm ON parking_whitelist_entry(community_id, status);

CREATE TABLE IF NOT EXISTS parking_waitlist_entry (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT NOT NULL,
    user_id         BIGINT NOT NULL,
    resident_name   VARCHAR(150) NOT NULL,
    resident_flat   VARCHAR(40),
    vehicle_type    VARCHAR(20) NOT NULL DEFAULT 'CAR',
    preferred_level VARCHAR(40) NOT NULL DEFAULT 'ANY',
    notes           VARCHAR(500),
    status          VARCHAR(30) NOT NULL DEFAULT 'WAITING',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_waitlist_comm ON parking_waitlist_entry(community_id, status, created_at);

CREATE TABLE IF NOT EXISTS parking_swap_request (
    id                   BIGSERIAL PRIMARY KEY,
    community_id         BIGINT NOT NULL,
    requester_user_id    BIGINT NOT NULL,
    requester_name       VARCHAR(150) NOT NULL,
    requester_flat       VARCHAR(40),
    current_spot_number  VARCHAR(30),
    current_level        VARCHAR(40),
    target_spot_number   VARCHAR(30) NOT NULL,
    target_level         VARCHAR(40),
    target_owner_flat    VARCHAR(40) NOT NULL,
    reason               VARCHAR(500),
    status               VARCHAR(30) NOT NULL DEFAULT 'PENDING_NEIGHBOR',
    responded_by_user_id BIGINT,
    responded_at         TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_parking_swap_comm ON parking_swap_request(community_id, status);

CREATE TABLE IF NOT EXISTS ev_charger_booking (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT NOT NULL,
    charger_id      BIGINT NOT NULL REFERENCES ev_charger(id),
    resident_id     BIGINT NOT NULL,
    vehicle_number  VARCHAR(30) NOT NULL,
    booking_date    DATE NOT NULL,
    start_time      TIME NOT NULL,
    duration_hours  INTEGER NOT NULL DEFAULT 1,
    status          VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_ev_charger_booking_comm ON ev_charger_booking(community_id, charger_id, booking_date, status);

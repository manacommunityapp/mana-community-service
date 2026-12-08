-- V677: School bus route telemetry metadata and resident geofence alert configuration

ALTER TABLE school_bus
    ADD COLUMN IF NOT EXISTS route_number        VARCHAR(40),
    ADD COLUMN IF NOT EXISTS capacity            INTEGER NOT NULL DEFAULT 36,
    ADD COLUMN IF NOT EXISTS eta_minutes         INTEGER,
    ADD COLUMN IF NOT EXISTS speed_kmph          INTEGER,
    ADD COLUMN IF NOT EXISTS current_stop        VARCHAR(150),
    ADD COLUMN IF NOT EXISTS next_stop           VARCHAR(150),
    ADD COLUMN IF NOT EXISTS morning_pickup_time VARCHAR(20),
    ADD COLUMN IF NOT EXISTS afternoon_drop_time VARCHAR(20),
    ADD COLUMN IF NOT EXISTS progress_percent    INTEGER NOT NULL DEFAULT 0;

ALTER TABLE school_bus_registered_child
    ADD COLUMN IF NOT EXISTS rfid_card_number    VARCHAR(60),
    ADD COLUMN IF NOT EXISTS boarding_status     VARCHAR(30) NOT NULL DEFAULT 'EXPECTED',
    ADD COLUMN IF NOT EXISTS last_scan_timestamp VARCHAR(80),
    ADD COLUMN IF NOT EXISTS temperature         NUMERIC(5,2);

CREATE TABLE IF NOT EXISTS school_bus_geofence_config (
    id                          BIGSERIAL PRIMARY KEY,
    community_id                BIGINT    NOT NULL REFERENCES community(id) ON DELETE CASCADE,
    bus_id                      BIGINT    NOT NULL REFERENCES school_bus(id) ON DELETE CASCADE,
    user_id                     BIGINT    NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    proximity_meters            INTEGER   NOT NULL DEFAULT 500,
    notify_on_school_departure  BOOLEAN   NOT NULL DEFAULT TRUE,
    notify_on_gate_arrival      BOOLEAN   NOT NULL DEFAULT TRUE,
    sms_notifications           BOOLEAN   NOT NULL DEFAULT FALSE,
    push_notifications          BOOLEAN   NOT NULL DEFAULT TRUE,
    created_at                  TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at                  TIMESTAMP NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_school_bus_geofence_bus_user UNIQUE (bus_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_school_bus_geofence_comm ON school_bus_geofence_config(community_id, bus_id);

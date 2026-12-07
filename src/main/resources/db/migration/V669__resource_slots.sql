-- Slots an amenity's manager sets by hand instead of equal slots from opening to closing.
CREATE TABLE IF NOT EXISTS resource_slot (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    day_of_week VARCHAR(15),
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    label VARCHAR(60)
);
CREATE INDEX IF NOT EXISTS idx_resource_slot_resource ON resource_slot (resource_id, day_of_week);

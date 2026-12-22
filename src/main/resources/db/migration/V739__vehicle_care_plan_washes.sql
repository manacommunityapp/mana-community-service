-- Vehicle care (Washcaro): which services a wash plan covers, and which plan paid for a
-- booking, so a cancelled or expired booking can give the wash back.
ALTER TABLE vehicle_service_catalog
    ADD COLUMN IF NOT EXISTS plan_eligible BOOLEAN NOT NULL DEFAULT FALSE;

-- A plan wash is the everyday wash: the express exterior wash for cars and SUVs, and the
-- full wash for bikes. Deeper services (interior, detailing, coating) are paid for.
UPDATE vehicle_service_catalog
   SET plan_eligible = TRUE
 WHERE name IN ('Express Exterior Wash', 'Bike Full Service Wash');

ALTER TABLE vehicle_care_booking
    ADD COLUMN IF NOT EXISTS plan_id BIGINT REFERENCES vehicle_care_plan(id);

CREATE INDEX IF NOT EXISTS idx_vehicle_care_booking_open
    ON vehicle_care_booking(community_id, status) WHERE technician_id IS NULL;

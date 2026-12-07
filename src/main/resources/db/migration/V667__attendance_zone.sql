-- How far from the society a mobile attendance punch is accepted.
ALTER TABLE community ADD COLUMN IF NOT EXISTS attendance_radius_m INT;

-- How many parking slots one flat may hold.
ALTER TABLE community ADD COLUMN IF NOT EXISTS parking_limit_per_flat INT;


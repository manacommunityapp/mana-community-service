-- A generator run started from the app is recorded on the generator until it is stopped, so any operator can stop it.
ALTER TABLE generator_assets ADD COLUMN IF NOT EXISTS run_started_at TIMESTAMP;
ALTER TABLE generator_assets ADD COLUMN IF NOT EXISTS run_start_fuel_liters NUMERIC(10, 2);
ALTER TABLE generator_assets ADD COLUMN IF NOT EXISTS run_reason VARCHAR(40);
ALTER TABLE generator_assets ADD COLUMN IF NOT EXISTS run_operator VARCHAR(100);

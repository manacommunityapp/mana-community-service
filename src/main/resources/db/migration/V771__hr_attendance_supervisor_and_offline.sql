-- Supervisor punch: a supervisor can check a worker in or out from their own phone.
-- Record who did, so a punch made on someone's behalf is always traceable.
ALTER TABLE hr_attendance_logs
    ADD COLUMN IF NOT EXISTS recorded_by_user_id BIGINT;

-- Offline check-in: the phone records a punch with its own id and time and syncs it later.
-- The id is unique so a punch synced twice is recorded once.
ALTER TABLE hr_attendance_logs
    ADD COLUMN IF NOT EXISTS offline_punch_id VARCHAR(64);
CREATE UNIQUE INDEX IF NOT EXISTS ux_hr_attendance_logs_offline_punch
    ON hr_attendance_logs (offline_punch_id) WHERE offline_punch_id IS NOT NULL;

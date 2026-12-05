-- Keeps the selfie taken with an attendance punch.
ALTER TABLE hr_attendance_logs ADD COLUMN IF NOT EXISTS selfie_media_id VARCHAR(64);

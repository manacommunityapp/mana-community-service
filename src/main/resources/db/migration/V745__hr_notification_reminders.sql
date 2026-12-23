-- HR notifications: remember which time-based reminders went out so each is sent once.
ALTER TABLE hr_employee_shifts
    ADD COLUMN IF NOT EXISTS missed_check_in_alerted_at TIMESTAMP;

ALTER TABLE hr_employee_documents
    ADD COLUMN IF NOT EXISTS expiry_reminder_stage INTEGER NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_hr_employee_shifts_date_unalerted
    ON hr_employee_shifts (shift_date) WHERE missed_check_in_alerted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_hr_employee_documents_expiry
    ON hr_employee_documents (expiry_date) WHERE expiry_date IS NOT NULL;

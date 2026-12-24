-- Payroll runs: record when the person who processed a run also approved it (only allowed when the
-- organisation has no other HR admin or HR manager).
ALTER TABLE hr_payroll_runs
    ADD COLUMN IF NOT EXISTS self_approved BOOLEAN NOT NULL DEFAULT FALSE;

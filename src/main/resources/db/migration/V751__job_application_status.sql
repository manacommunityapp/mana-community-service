-- Job posters accept or reject applications; applicants can withdraw while the job is open.
ALTER TABLE job_application ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

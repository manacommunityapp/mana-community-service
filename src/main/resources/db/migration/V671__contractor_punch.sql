-- Gate entry and exit records for contractor workers.
CREATE TABLE IF NOT EXISTS hr_contractor_punch (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    worker_id BIGINT NOT NULL REFERENCES hr_contractor_worker(id) ON DELETE CASCADE,
    direction VARCHAR(3) NOT NULL,
    punched_at TIMESTAMP NOT NULL,
    punched_by BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_hr_contractor_punch_community ON hr_contractor_punch (community_id, punched_at);

-- Backfill 'Create Service Request' permission for existing resident/member roles so
-- community residents can create interiors projects, accept quotes, and pay milestones.
INSERT INTO role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, 'Create Service Request', NULL
FROM roles r
WHERE UPPER(r.name) IN ('MEMBER', 'USER', 'RESIDENT', 'OWNER', 'TENANT')
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions rp
      WHERE rp.role_id = r.id
        AND rp.permission_key = 'Create Service Request'
        AND rp.user_id IS NULL
  );

-- Pre-quote / execution site visit scheduling & measurement logs for interiors projects.
CREATE TABLE IF NOT EXISTS interior_site_visit (
    id BIGSERIAL PRIMARY KEY,
    service_request_id BIGINT NOT NULL REFERENCES service_request(id) ON DELETE CASCADE,
    provider_id BIGINT NOT NULL REFERENCES service_provider(id) ON DELETE CASCADE,
    requested_by BIGINT NOT NULL REFERENCES app_user(id),
    scheduled_date DATE NOT NULL,
    time_slot VARCHAR(40),
    status VARCHAR(24) NOT NULL DEFAULT 'REQUESTED',
    visit_notes TEXT,
    measurements_summary TEXT,
    confirmed_by BIGINT REFERENCES app_user(id),
    confirmed_at TIMESTAMP,
    completed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_interior_site_visit_project
    ON interior_site_visit(service_request_id, scheduled_date, id);
CREATE INDEX IF NOT EXISTS idx_interior_site_visit_provider
    ON interior_site_visit(provider_id, status);

-- Quote revision tracking on sp_service_quote.
ALTER TABLE sp_service_quote
    ADD COLUMN IF NOT EXISTS version_number INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS revision_requested BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS revision_note TEXT,
    ADD COLUMN IF NOT EXISTS revision_requested_at TIMESTAMP;

-- Optional link between an escrow payment milestone and a work-order checklist milestone ID.
ALTER TABLE interior_payment_milestone
    ADD COLUMN IF NOT EXISTS work_milestone_id VARCHAR(64);

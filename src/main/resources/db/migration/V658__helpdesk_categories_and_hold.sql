-- Categories a society defines for itself, each handled by a department.
CREATE TABLE IF NOT EXISTS helpdesk_category (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    base_category VARCHAR(30) NOT NULL,
    department VARCHAR(80),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_helpdesk_category UNIQUE (community_id, name)
);
ALTER TABLE helpdesk_ticket ADD COLUMN IF NOT EXISTS department VARCHAR(80);
ALTER TABLE helpdesk_ticket ADD COLUMN IF NOT EXISTS hold_reason VARCHAR(500);
ALTER TABLE helpdesk_ticket ADD COLUMN IF NOT EXISTS held_at TIMESTAMP;
ALTER TABLE helpdesk_ticket ADD COLUMN IF NOT EXISTS held_minutes BIGINT;

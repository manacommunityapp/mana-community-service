CREATE TABLE IF NOT EXISTS community_migration_project (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL REFERENCES community(id) ON DELETE CASCADE,
    source_system VARCHAR(120) NOT NULL,
    target_unit_count INTEGER NOT NULL CHECK (target_unit_count > 0),
    target_cutover_at TIMESTAMPTZ,
    status VARCHAR(30) NOT NULL DEFAULT 'PLANNING',
    notes VARCHAR(2000),
    created_by BIGINT NOT NULL REFERENCES app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_migration_project_community_created
    ON community_migration_project (community_id, created_at DESC);

CREATE TABLE IF NOT EXISTS community_migration_project_module (
    project_id BIGINT NOT NULL REFERENCES community_migration_project(id) ON DELETE CASCADE,
    module_key VARCHAR(50) NOT NULL,
    PRIMARY KEY (project_id, module_key)
);

CREATE TABLE IF NOT EXISTS community_migration_milestone (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES community_migration_project(id) ON DELETE CASCADE,
    code VARCHAR(40) NOT NULL,
    title VARCHAR(160) NOT NULL,
    sequence_no INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PLANNED',
    owner_name VARCHAR(120),
    due_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    updated_by BIGINT NOT NULL REFERENCES app_user(id),
    notes VARCHAR(2000),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_migration_project_milestone UNIQUE (project_id, code)
);

CREATE TABLE IF NOT EXISTS community_migration_reconciliation (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES community_migration_project(id) ON DELETE CASCADE,
    module_key VARCHAR(50) NOT NULL,
    source_rows BIGINT NOT NULL CHECK (source_rows >= 0),
    target_rows BIGINT NOT NULL CHECK (target_rows >= 0),
    error_rows BIGINT NOT NULL DEFAULT 0 CHECK (error_rows >= 0),
    duplicate_rows BIGINT NOT NULL DEFAULT 0 CHECK (duplicate_rows >= 0),
    source_control_total NUMERIC(19,2),
    target_control_total NUMERIC(19,2),
    evidence_reference VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES app_user(id),
    approved_by BIGINT REFERENCES app_user(id),
    approved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_migration_recon_project_module
    ON community_migration_reconciliation (project_id, module_key, created_at DESC);

CREATE TABLE IF NOT EXISTS community_migration_import_batch (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES community_migration_project(id) ON DELETE CASCADE,
    module_key VARCHAR(50) NOT NULL,
    file_name VARCHAR(180) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    encrypted_csv TEXT NOT NULL,
    row_count BIGINT NOT NULL CHECK (row_count >= 0),
    valid_rows BIGINT NOT NULL CHECK (valid_rows >= 0),
    error_rows BIGINT NOT NULL CHECK (error_rows >= 0),
    duplicate_rows BIGINT NOT NULL CHECK (duplicate_rows >= 0),
    debit_total NUMERIC(19,2),
    credit_total NUMERIC(19,2),
    validation_errors TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_migration_import_project_module
    ON community_migration_import_batch (project_id, module_key, created_at DESC);

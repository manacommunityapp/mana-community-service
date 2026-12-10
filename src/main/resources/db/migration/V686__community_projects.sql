-- Community projects with their milestones and recorded expenses.
CREATE TABLE IF NOT EXISTS cp_project (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    governance_proposal_id VARCHAR(60),
    governance_resolution_id VARCHAR(60),
    project_manager VARCHAR(160),
    start_date DATE,
    target_date DATE NOT NULL,
    completed_date DATE,
    approved_budget NUMERIC(14, 2) NOT NULL,
    funding_source VARCHAR(30) NOT NULL,
    approved_by VARCHAR(160),
    approved_date DATE,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cp_project_community ON cp_project (community_id);

CREATE TABLE IF NOT EXISTS cp_project_milestone (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES cp_project(id) ON DELETE CASCADE,
    title VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    due_date DATE NOT NULL,
    completed_date DATE,
    progress_percent INT NOT NULL DEFAULT 0,
    assigned_to VARCHAR(160)
);
CREATE INDEX IF NOT EXISTS idx_cp_project_milestone_project ON cp_project_milestone (project_id);

CREATE TABLE IF NOT EXISTS cp_project_expense (
    id BIGSERIAL PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES cp_project(id) ON DELETE CASCADE,
    description VARCHAR(300) NOT NULL,
    amount NUMERIC(14, 2) NOT NULL,
    expense_date DATE NOT NULL,
    category VARCHAR(30) NOT NULL,
    invoice_number VARCHAR(60),
    vendor_name VARCHAR(160),
    approved_by VARCHAR(160),
    payment_mode VARCHAR(10) NOT NULL,
    payment_ref VARCHAR(80),
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cp_project_expense_project ON cp_project_expense (project_id);

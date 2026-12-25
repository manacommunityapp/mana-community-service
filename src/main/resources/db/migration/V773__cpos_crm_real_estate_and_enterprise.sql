-- V773__cpos_crm_real_estate_and_enterprise.sql
-- Adds Real Estate-specific CRM modules (custom/project pipelines, unit inventory linking,
-- site visit calendar, pre-launch registrations), visual workflow rules, portal dedup,
-- behaviour-based scoring boost, and auto-WhatsApp inbound configuration.

ALTER TABLE cpos_crm_lead
    ADD COLUMN IF NOT EXISTS pipeline_id            BIGINT NULL,
    ADD COLUMN IF NOT EXISTS project_name           VARCHAR(160) NULL,
    ADD COLUMN IF NOT EXISTS unit_id                BIGINT NULL,
    ADD COLUMN IF NOT EXISTS unit_number            VARCHAR(80) NULL,
    ADD COLUMN IF NOT EXISTS portal_lead_id         VARCHAR(120) NULL,
    ADD COLUMN IF NOT EXISTS engagement_score_boost INT NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_cpos_crm_lead_portal_id ON cpos_crm_lead (community_id, portal_lead_id);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_lead_project   ON cpos_crm_lead (community_id, project_name);

ALTER TABLE cpos_crm_inbound_config
    ADD COLUMN IF NOT EXISTS auto_whatsapp_enabled  BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS auto_whatsapp_template VARCHAR(120) NULL DEFAULT 'crm_lead_welcome';

CREATE TABLE IF NOT EXISTS cpos_crm_pipeline (
    id            BIGSERIAL PRIMARY KEY,
    community_id  BIGINT       NOT NULL REFERENCES community(id),
    name          VARCHAR(160) NOT NULL,
    project_name  VARCHAR(160) NULL,
    pipeline_type VARCHAR(40)  NOT NULL DEFAULT 'SALE',
    stages_json   TEXT         NOT NULL,
    is_default    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_pipeline_comm ON cpos_crm_pipeline (community_id);

CREATE TABLE IF NOT EXISTS cpos_crm_unit (
    id               BIGSERIAL PRIMARY KEY,
    community_id     BIGINT         NOT NULL REFERENCES community(id),
    project_name     VARCHAR(160)   NOT NULL,
    tower            VARCHAR(80)    NOT NULL,
    floor_number     INT            NOT NULL DEFAULT 1,
    unit_number      VARCHAR(80)    NOT NULL,
    configuration    VARCHAR(40)    NOT NULL DEFAULT '3BHK',
    carpet_area_sqft INT            NOT NULL DEFAULT 1400,
    base_price_lakhs DECIMAL(10, 2) NOT NULL DEFAULT 100.00,
    status           VARCHAR(30)    NOT NULL DEFAULT 'AVAILABLE',
    held_by_lead_id  BIGINT         NULL,
    hold_expires_at  TIMESTAMPTZ    NULL,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uq_cpos_crm_unit_number UNIQUE (community_id, project_name, unit_number)
);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_unit_comm_status ON cpos_crm_unit (community_id, status);

CREATE TABLE IF NOT EXISTS cpos_crm_site_visit (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT       NOT NULL REFERENCES community(id),
    lead_id      BIGINT       NOT NULL REFERENCES cpos_crm_lead(id) ON DELETE CASCADE,
    unit_id      BIGINT       NULL,
    unit_number  VARCHAR(80)  NULL,
    project_name VARCHAR(160) NULL,
    agent_name   VARCHAR(160) NULL,
    scheduled_at TIMESTAMPTZ  NOT NULL,
    duration_min INT          NOT NULL DEFAULT 45,
    status       VARCHAR(30)  NOT NULL DEFAULT 'SCHEDULED',
    notes        VARCHAR(1000) NULL,
    feedback     VARCHAR(1000) NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_visit_comm_time ON cpos_crm_site_visit (community_id, scheduled_at);

CREATE TABLE IF NOT EXISTS cpos_crm_prelaunch_registration (
    id                BIGSERIAL PRIMARY KEY,
    community_id      BIGINT       NOT NULL REFERENCES community(id),
    project_name      VARCHAR(160) NOT NULL,
    full_name         VARCHAR(200) NOT NULL,
    phone             VARCHAR(40)  NOT NULL,
    email             VARCHAR(255) NULL,
    preferred_config  VARCHAR(60)  NULL,
    budget_lakhs      INT          NOT NULL DEFAULT 0,
    source            VARCHAR(60)  NOT NULL DEFAULT 'PRE_LAUNCH',
    status            VARCHAR(30)  NOT NULL DEFAULT 'REGISTERED',
    converted_lead_id BIGINT       NULL,
    notes             VARCHAR(1000) NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_prelaunch_comm ON cpos_crm_prelaunch_registration (community_id, project_name);

CREATE TABLE IF NOT EXISTS cpos_crm_workflow_rule (
    id                       BIGSERIAL PRIMARY KEY,
    community_id             BIGINT       NOT NULL REFERENCES community(id),
    name                     VARCHAR(160) NOT NULL,
    trigger_event            VARCHAR(60)  NOT NULL,
    condition_stage          VARCHAR(60)  NULL,
    condition_min_budget_lakhs INT        NULL,
    action_type              VARCHAR(60)  NOT NULL,
    action_config_json       TEXT         NULL,
    active                   BOOLEAN      NOT NULL DEFAULT TRUE,
    execution_count          INT          NOT NULL DEFAULT 0,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cpos_crm_workflow_comm ON cpos_crm_workflow_rule (community_id, trigger_event, active);

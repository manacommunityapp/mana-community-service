-- V790: Sync Flyway schema with Liquibase 202612270300 (resource_access_policy)
-- and 202612280500 (search_index geo columns)
CREATE TABLE IF NOT EXISTS manacommunity.resource_access_policy (
    id                 BIGSERIAL    PRIMARY KEY,
    resource_type      VARCHAR(48)  NOT NULL,
    resource_id        BIGINT       NOT NULL,
    owner_community_id BIGINT,
    visibility_tier    VARCHAR(32)  NOT NULL DEFAULT 'COMMUNITY_ONLY',
    allow_external     BOOLEAN      NOT NULL DEFAULT FALSE,
    max_external       INTEGER,
    allowed_cities     TEXT,
    allowed_pincodes   TEXT,
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_resource_access_policy_ref UNIQUE (resource_type, resource_id)
);

CREATE INDEX IF NOT EXISTS idx_resource_access_policy_visibility
    ON manacommunity.resource_access_policy (visibility_tier, resource_type);

ALTER TABLE IF EXISTS manacommunity.search_index
    ADD COLUMN IF NOT EXISTS city      VARCHAR(120),
    ADD COLUMN IF NOT EXISTS area      VARCHAR(160),
    ADD COLUMN IF NOT EXISTS latitude  DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;

CREATE INDEX IF NOT EXISTS idx_search_index_public_city_area
    ON manacommunity.search_index (visibility, city, area);

-- V678: AdTech campaign authoring metadata, advertisers, placements, community inventory, leads, activations and audit log

CREATE SCHEMA IF NOT EXISTS adtech;

ALTER TABLE adtech.ad_campaigns
    ADD COLUMN IF NOT EXISTS advertiser_id UUID,
    ADD COLUMN IF NOT EXISTS objective VARCHAR(50) NOT NULL DEFAULT 'AWARENESS',
    ADD COLUMN IF NOT EXISTS brief_summary TEXT;

ALTER TABLE adtech.ad_impressions
    ADD COLUMN IF NOT EXISTS viewable BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE IF NOT EXISTS adtech.ad_placements (
    placement_id              VARCHAR(100) PRIMARY KEY,
    name                      VARCHAR(200) NOT NULL,
    channel                   VARCHAR(50)  NOT NULL,
    supported_creative_types  VARCHAR(300) NOT NULL,
    description               TEXT         NOT NULL,
    width_px                  INTEGER      NOT NULL,
    height_px                 INTEGER      NOT NULL,
    minimum_cpm_paise         BIGINT       NOT NULL DEFAULT 5000,
    resident_action_safe      BOOLEAN      NOT NULL DEFAULT TRUE
);

INSERT INTO adtech.ad_placements (placement_id, name, channel, supported_creative_types, description, width_px, height_px, minimum_cpm_paise, resident_action_safe)
VALUES
    ('community_feed', 'Community Feed Banner', 'IN_APP_WEB', 'BANNER,NATIVE,VIDEO', 'High-visibility card inside the resident community notice & social feed.', 1200, 400, 12000, TRUE),
    ('gate_pass_interstitial', 'Gate Pass Confirmation', 'MOBILE_GATE', 'BANNER,INTERSTITIAL', 'Full-width card shown after visitor gate pass approval.', 1080, 540, 15000, TRUE),
    ('marketplace_ribbon', 'Marketplace Top Ribbon', 'MARKETPLACE', 'BANNER,NATIVE', 'Featured spotlight banner in the hyperlocal commerce hub.', 1200, 300, 10000, TRUE),
    ('clubhouse_kiosk', 'Clubhouse Kiosk Display', 'KIOSK', 'BANNER,VIDEO', 'Offline lobby display placement near kiosk sampling booths.', 1920, 1080, 18000, FALSE)
ON CONFLICT (placement_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS adtech.ad_advertisers (
    id                 BIGSERIAL    PRIMARY KEY,
    advertiser_id      UUID         NOT NULL UNIQUE,
    company_name       VARCHAR(255) NOT NULL,
    brand_name         VARCHAR(255) NOT NULL,
    contact_name       VARCHAR(200) NOT NULL,
    contact_email      VARCHAR(255) NOT NULL,
    contact_phone      VARCHAR(50)  NOT NULL,
    website_url        VARCHAR(500),
    business_category  VARCHAR(120),
    status             VARCHAR(30)  NOT NULL DEFAULT 'PROSPECT',
    notes              TEXT,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS adtech.ad_community_inventory (
    id                   BIGSERIAL    PRIMARY KEY,
    community_id         BIGINT       NOT NULL,
    placement_id         VARCHAR(100) NOT NULL,
    participation_status VARCHAR(30)  NOT NULL DEFAULT 'PENDING',
    minimum_cpm_paise    BIGINT,
    available_from       TIMESTAMPTZ,
    available_until      TIMESTAMPTZ,
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_ad_community_inventory UNIQUE (community_id, placement_id)
);

CREATE TABLE IF NOT EXISTS adtech.ad_campaign_leads (
    id                 BIGSERIAL   PRIMARY KEY,
    lead_id            UUID        NOT NULL UNIQUE,
    campaign_id        UUID        NOT NULL,
    impression_id      UUID,
    resident_id        BIGINT      NOT NULL,
    community_id       BIGINT      NOT NULL,
    consent_to_contact BOOLEAN     NOT NULL DEFAULT TRUE,
    note               TEXT,
    status             VARCHAR(30) NOT NULL DEFAULT 'NEW',
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ad_campaign_leads_campaign ON adtech.ad_campaign_leads (campaign_id, created_at DESC);

CREATE TABLE IF NOT EXISTS adtech.ad_campaign_activations (
    id                  BIGSERIAL    PRIMARY KEY,
    activation_id       UUID         NOT NULL UNIQUE,
    campaign_id         UUID         NOT NULL,
    community_id        BIGINT       NOT NULL,
    activation_type     VARCHAR(50)  NOT NULL,
    title               VARCHAR(255) NOT NULL,
    starts_at           TIMESTAMPTZ  NOT NULL,
    ends_at             TIMESTAMPTZ  NOT NULL,
    expected_attendance INTEGER,
    actual_attendance   INTEGER,
    status              VARCHAR(30)  NOT NULL DEFAULT 'SCHEDULED',
    operational_notes   TEXT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ad_campaign_activations_campaign ON adtech.ad_campaign_activations (campaign_id, starts_at);

CREATE TABLE IF NOT EXISTS adtech.ad_campaign_audit (
    id              BIGSERIAL   PRIMARY KEY,
    campaign_id     UUID        NOT NULL,
    action          VARCHAR(60) NOT NULL,
    actor_id        BIGINT,
    previous_status VARCHAR(30),
    new_status      VARCHAR(30),
    detail          TEXT,
    occurred_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ad_campaign_audit_campaign ON adtech.ad_campaign_audit (campaign_id, occurred_at DESC);

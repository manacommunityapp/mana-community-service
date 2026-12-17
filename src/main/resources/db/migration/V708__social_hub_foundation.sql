-- ============================================================================
-- V706: Mana Social Hub unified circle foundation (additive, idempotent backfill)
-- Schema: manacommunity
--
-- Adds a common circle identity/capability/membership/invitation model and
-- backfills existing kitty_circle and social_groups rows without dropping or
-- renaming any legacy table. Kitty circle IDs are preserved; legacy social
-- group IDs are allocated collision-free and recorded in
-- social_circle_legacy_map. No circles are auto-merged.
-- ============================================================================

CREATE TABLE IF NOT EXISTS manacommunity.social_circle (
    id                     BIGSERIAL PRIMARY KEY,
    community_id           BIGINT NOT NULL REFERENCES manacommunity.community(id),
    name                   VARCHAR(150) NOT NULL,
    description            TEXT,
    category_code          VARCHAR(50) NOT NULL DEFAULT 'GENERAL_SOCIAL',
    privacy_type           VARCHAR(30) NOT NULL DEFAULT 'PRIVATE'
                           CHECK (privacy_type IN ('COMMUNITY_PUBLIC', 'PRIVATE', 'INVITE_ONLY')),
    approval_required      BOOLEAN NOT NULL DEFAULT TRUE,
    max_members            INTEGER CHECK (max_members IS NULL OR max_members > 0),
    allow_external_members BOOLEAN NOT NULL DEFAULT FALSE,
    max_external_members   INTEGER CHECK (max_external_members IS NULL OR max_external_members >= 0),
    cover_image_url        VARCHAR(500),
    timezone               VARCHAR(50) NOT NULL DEFAULT 'Asia/Kolkata',
    status                 VARCHAR(30) NOT NULL DEFAULT 'ACTIVE'
                           CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'SUSPENDED', 'ARCHIVED', 'CLOSED')),
    created_by_user_id     BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at             TIMESTAMPTZ,
    version                BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_social_circle_community_status
    ON manacommunity.social_circle (community_id, status);
CREATE INDEX IF NOT EXISTS idx_social_circle_discover
    ON manacommunity.social_circle (community_id, category_code, privacy_type);
CREATE INDEX IF NOT EXISTS idx_social_circle_creator
    ON manacommunity.social_circle (created_by_user_id);

CREATE TABLE IF NOT EXISTS manacommunity.social_circle_capability (
    circle_id          BIGINT NOT NULL REFERENCES manacommunity.social_circle(id) ON DELETE CASCADE,
    capability_code    VARCHAR(40) NOT NULL
                       CHECK (capability_code IN (
                           'MEMBERSHIP', 'CHAT', 'FEED_POLLS', 'EVENTS', 'EXPENSES',
                           'KITTY_LEDGER', 'GAMES', 'VENDORS', 'ANALYTICS'
                       )),
    enabled            BOOLEAN NOT NULL DEFAULT FALSE,
    config_json        JSONB,
    enabled_by_user_id BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    enabled_at         TIMESTAMPTZ,
    PRIMARY KEY (circle_id, capability_code)
);

CREATE TABLE IF NOT EXISTS manacommunity.social_circle_member (
    id                    BIGSERIAL PRIMARY KEY,
    circle_id             BIGINT NOT NULL REFERENCES manacommunity.social_circle(id) ON DELETE CASCADE,
    community_id          BIGINT NOT NULL REFERENCES manacommunity.community(id),
    user_id               BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    role_code             VARCHAR(30) NOT NULL DEFAULT 'MEMBER'
                          CHECK (role_code IN ('OWNER', 'ADMIN', 'TREASURER', 'HOST', 'MEMBER', 'GUEST')),
    status                VARCHAR(30) NOT NULL DEFAULT 'ACTIVE'
                          CHECK (status IN ('REQUESTED', 'INVITED', 'ACTIVE', 'REJECTED', 'SUSPENDED', 'LEFT', 'REMOVED', 'PENDING')),
    is_external           BOOLEAN NOT NULL DEFAULT FALSE,
    sponsor_user_id       BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    external_society_name VARCHAR(150),
    upi_vpa               VARCHAR(120),
    joined_at             TIMESTAMPTZ,
    approved_by_user_id   BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    approved_at           TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version               BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_social_circle_member UNIQUE (circle_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_social_circle_member_user
    ON manacommunity.social_circle_member (user_id, status);
CREATE INDEX IF NOT EXISTS idx_social_circle_member_circle
    ON manacommunity.social_circle_member (circle_id, status);

CREATE TABLE IF NOT EXISTS manacommunity.social_circle_invitation (
    id                   BIGSERIAL PRIMARY KEY,
    circle_id            BIGINT NOT NULL REFERENCES manacommunity.social_circle(id) ON DELETE CASCADE,
    community_id         BIGINT NOT NULL REFERENCES manacommunity.community(id),
    invited_user_id      BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    invited_email        VARCHAR(255),
    invited_phone        VARCHAR(30),
    invited_by_user_id   BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    token_hash           VARCHAR(128) NOT NULL UNIQUE,
    status               VARCHAR(30) NOT NULL DEFAULT 'PENDING'
                         CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'REVOKED')),
    expires_at           TIMESTAMPTZ NOT NULL,
    accepted_at          TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version              BIGINT NOT NULL DEFAULT 0,
    legacy_source_system VARCHAR(40),
    legacy_source_id     BIGINT
);

CREATE INDEX IF NOT EXISTS idx_social_circle_invitation_circle
    ON manacommunity.social_circle_invitation (circle_id, status);
CREATE INDEX IF NOT EXISTS idx_social_circle_invitation_invited_user
    ON manacommunity.social_circle_invitation (invited_user_id, status);
CREATE INDEX IF NOT EXISTS idx_social_circle_invitation_phone
    ON manacommunity.social_circle_invitation (invited_phone, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_social_circle_invitation_legacy
    ON manacommunity.social_circle_invitation (legacy_source_system, legacy_source_id)
    WHERE legacy_source_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.social_circle_join_request (
    id                    BIGSERIAL PRIMARY KEY,
    circle_id             BIGINT NOT NULL REFERENCES manacommunity.social_circle(id) ON DELETE CASCADE,
    community_id          BIGINT NOT NULL REFERENCES manacommunity.community(id),
    user_id               BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    message               TEXT,
    status                VARCHAR(30) NOT NULL DEFAULT 'PENDING'
                          CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    reviewed_by_user_id   BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    reviewed_at           TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version               BIGINT NOT NULL DEFAULT 0,
    legacy_source_system  VARCHAR(40),
    legacy_source_id      BIGINT
);

CREATE INDEX IF NOT EXISTS idx_social_circle_join_request_circle
    ON manacommunity.social_circle_join_request (circle_id, status);
CREATE INDEX IF NOT EXISTS idx_social_circle_join_request_user
    ON manacommunity.social_circle_join_request (user_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_social_circle_join_request_legacy
    ON manacommunity.social_circle_join_request (legacy_source_system, legacy_source_id)
    WHERE legacy_source_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.social_circle_legacy_map (
    source_system   VARCHAR(30) NOT NULL CHECK (source_system IN ('KITTY_CIRCLE', 'SOCIAL_GROUP')),
    source_id       BIGINT NOT NULL,
    circle_id       BIGINT NOT NULL REFERENCES manacommunity.social_circle(id) ON DELETE CASCADE,
    migrated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    migration_batch VARCHAR(80) NOT NULL,
    PRIMARY KEY (source_system, source_id),
    UNIQUE (circle_id, source_system)
);

CREATE INDEX IF NOT EXISTS idx_social_circle_legacy_map_circle
    ON manacommunity.social_circle_legacy_map (circle_id);

-- ----------------------------------------------------------------------------
-- Backfill 1: kitty circles, preserving their IDs 1:1.
-- ----------------------------------------------------------------------------
INSERT INTO manacommunity.social_circle (
    id, community_id, name, description, category_code, privacy_type,
    approval_required, max_members, allow_external_members, max_external_members,
    timezone, status, created_by_user_id, created_at, updated_at, deleted_at, version
)
SELECT
    kc.id,
    kc.community_id,
    LEFT(COALESCE(NULLIF(TRIM(kc.circle_name), ''), 'Kitty Circle'), 150),
    kc.description,
    COALESCE(NULLIF(UPPER(TRIM(kc.category_code)), ''), 'KITTY_PARTY'),
    CASE UPPER(TRIM(COALESCE(kc.privacy_type, 'PRIVATE')))
        WHEN 'COMMUNITY_PUBLIC' THEN 'COMMUNITY_PUBLIC'
        WHEN 'PUBLIC' THEN 'COMMUNITY_PUBLIC'
        WHEN 'INVITE_ONLY' THEN 'INVITE_ONLY'
        ELSE 'PRIVATE'
    END,
    COALESCE(kc.approval_required, TRUE),
    CASE WHEN kc.max_members > 0 THEN kc.max_members ELSE NULL END,
    COALESCE(kc.allow_external_members, FALSE),
    GREATEST(COALESCE(kc.max_external_members, 3), 0),
    COALESCE(NULLIF(TRIM(kc.timezone), ''), 'Asia/Kolkata'),
    CASE
        WHEN kc.deleted_at IS NOT NULL THEN 'ARCHIVED'
        WHEN kc.status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'SUSPENDED', 'ARCHIVED', 'CLOSED') THEN kc.status
        ELSE 'SUSPENDED'
    END,
    kc.created_by,
    COALESCE(kc.created_at, NOW()),
    COALESCE(kc.updated_at, kc.created_at, NOW()),
    kc.deleted_at,
    0
FROM manacommunity.kitty_circle kc
ON CONFLICT (id) DO NOTHING;

INSERT INTO manacommunity.social_circle_legacy_map (
    source_system, source_id, circle_id, migrated_at, migration_batch
)
SELECT 'KITTY_CIRCLE', kc.id, sc.id, NOW(), 'V706_SOCIAL_HUB_FOUNDATION'
FROM manacommunity.kitty_circle kc
JOIN manacommunity.social_circle sc ON sc.id = kc.id
ON CONFLICT (source_system, source_id) DO NOTHING;

-- Advance the sequence past preserved kitty IDs before allocating social group IDs.
SELECT setval(
    pg_get_serial_sequence('manacommunity.social_circle', 'id'),
    GREATEST(COALESCE((SELECT MAX(id) FROM manacommunity.social_circle), 1), 1),
    EXISTS (SELECT 1 FROM manacommunity.social_circle)
);

-- ----------------------------------------------------------------------------
-- Backfill 2: legacy social groups with collision-free generated IDs.
-- ----------------------------------------------------------------------------
DROP TABLE IF EXISTS _social_hub_sg_map;
CREATE TEMP TABLE _social_hub_sg_map (
    source_id BIGINT PRIMARY KEY,
    circle_id BIGINT NOT NULL
) ON COMMIT DROP;

INSERT INTO _social_hub_sg_map (source_id, circle_id)
SELECT sg.id, nextval(pg_get_serial_sequence('manacommunity.social_circle', 'id'))
FROM manacommunity.social_groups sg
WHERE NOT EXISTS (
    SELECT 1
    FROM manacommunity.social_circle_legacy_map lm
    WHERE lm.source_system = 'SOCIAL_GROUP' AND lm.source_id = sg.id
)
ORDER BY sg.id;

INSERT INTO manacommunity.social_circle (
    id, community_id, name, description, category_code, privacy_type,
    approval_required, max_members, allow_external_members, max_external_members,
    cover_image_url, timezone, status, created_by_user_id, created_at, updated_at,
    deleted_at, version
)
SELECT
    m.circle_id,
    sg.community_id,
    LEFT(COALESCE(NULLIF(TRIM(sg.name), ''), 'Social Circle'), 150),
    sg.description,
    COALESCE(NULLIF(UPPER(TRIM(sg.group_type)), ''), 'INTEREST'),
    CASE WHEN sg.is_private THEN 'PRIVATE' ELSE 'COMMUNITY_PUBLIC' END,
    CASE WHEN sg.is_private THEN TRUE ELSE FALSE END,
    CASE WHEN sg.max_members > 0 THEN sg.max_members ELSE NULL END,
    FALSE,
    NULL,
    sg.cover_image,
    'Asia/Kolkata',
    CASE WHEN sg.is_active THEN 'ACTIVE' ELSE 'ARCHIVED' END,
    sg.created_by,
    COALESCE(sg.created_at, NOW()),
    COALESCE(sg.created_at, NOW()),
    CASE WHEN sg.is_active THEN NULL ELSE NOW() END,
    0
FROM _social_hub_sg_map m
JOIN manacommunity.social_groups sg ON sg.id = m.source_id
ON CONFLICT (id) DO NOTHING;

INSERT INTO manacommunity.social_circle_legacy_map (
    source_system, source_id, circle_id, migrated_at, migration_batch
)
SELECT 'SOCIAL_GROUP', m.source_id, m.circle_id, NOW(), 'V706_SOCIAL_HUB_FOUNDATION'
FROM _social_hub_sg_map m
ON CONFLICT (source_system, source_id) DO NOTHING;

DROP TABLE IF EXISTS _social_hub_sg_map;

-- ----------------------------------------------------------------------------
-- Backfill 3: capability rows (explicit disabled rows make defaults auditable).
-- ----------------------------------------------------------------------------
INSERT INTO manacommunity.social_circle_capability (
    circle_id, capability_code, enabled, enabled_at
)
SELECT
    lm.circle_id,
    cap.capability_code,
    CASE WHEN lm.source_system = 'KITTY_CIRCLE'
         THEN cap.capability_code IN (
             'MEMBERSHIP', 'FEED_POLLS', 'EVENTS', 'EXPENSES',
             'KITTY_LEDGER', 'GAMES', 'VENDORS'
         )
         ELSE cap.capability_code IN (
             'MEMBERSHIP', 'CHAT', 'EVENTS', 'EXPENSES'
         )
    END,
    CASE WHEN (
        CASE WHEN lm.source_system = 'KITTY_CIRCLE'
             THEN cap.capability_code IN (
                 'MEMBERSHIP', 'FEED_POLLS', 'EVENTS', 'EXPENSES',
                 'KITTY_LEDGER', 'GAMES', 'VENDORS'
             )
             ELSE cap.capability_code IN (
                 'MEMBERSHIP', 'CHAT', 'EVENTS', 'EXPENSES'
             )
        END
    ) THEN NOW() ELSE NULL END
FROM manacommunity.social_circle_legacy_map lm
CROSS JOIN (VALUES
    ('MEMBERSHIP'), ('CHAT'), ('FEED_POLLS'), ('EVENTS'), ('EXPENSES'),
    ('KITTY_LEDGER'), ('GAMES'), ('VENDORS'), ('ANALYTICS')
) AS cap(capability_code)
ON CONFLICT (circle_id, capability_code) DO NOTHING;

-- ----------------------------------------------------------------------------
-- Backfill 4: members (kitty roles/status/external flags/UPI preserved; legacy
-- social group creator becomes OWNER, other legacy admins remain ADMIN).
-- ----------------------------------------------------------------------------
INSERT INTO manacommunity.social_circle_member (
    circle_id, community_id, user_id, role_code, status, is_external,
    sponsor_user_id, external_society_name, upi_vpa, joined_at,
    approved_by_user_id, approved_at, created_at, updated_at, version
)
SELECT
    lm.circle_id,
    km.community_id,
    km.user_id,
    CASE
        WHEN UPPER(km.role_code) IN ('OWNER', 'ADMIN', 'TREASURER', 'HOST', 'MEMBER', 'GUEST')
            THEN UPPER(km.role_code)
        ELSE 'MEMBER'
    END,
    CASE
        WHEN UPPER(km.membership_status) IN (
            'REQUESTED', 'INVITED', 'ACTIVE', 'REJECTED', 'SUSPENDED', 'LEFT', 'REMOVED', 'PENDING'
        ) THEN UPPER(km.membership_status)
        ELSE 'ACTIVE'
    END,
    COALESCE(km.is_external, FALSE),
    km.sponsor_user_id,
    km.external_society_name,
    km.upi_vpa,
    km.joined_at,
    km.approved_by,
    km.approved_at,
    COALESCE(km.created_at, NOW()),
    COALESCE(km.updated_at, km.created_at, NOW()),
    0
FROM manacommunity.kitty_circle_member km
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'KITTY_CIRCLE' AND lm.source_id = km.circle_id
ON CONFLICT (circle_id, user_id) DO NOTHING;

INSERT INTO manacommunity.social_circle_member (
    circle_id, community_id, user_id, role_code, status, is_external,
    joined_at, created_at, updated_at, version
)
SELECT
    lm.circle_id,
    sg.community_id,
    sgm.user_id,
    CASE
        WHEN sgm.user_id = sg.created_by AND UPPER(sgm.role) = 'ADMIN' THEN 'OWNER'
        WHEN UPPER(sgm.role) IN ('OWNER', 'ADMIN', 'TREASURER', 'HOST', 'MEMBER', 'GUEST')
            THEN UPPER(sgm.role)
        ELSE 'MEMBER'
    END,
    'ACTIVE',
    FALSE,
    COALESCE(sgm.joined_at, sg.created_at, NOW()),
    COALESCE(sgm.joined_at, sg.created_at, NOW()),
    COALESCE(sgm.joined_at, sg.created_at, NOW()),
    0
FROM manacommunity.social_group_members sgm
JOIN manacommunity.social_groups sg ON sg.id = sgm.group_id
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'SOCIAL_GROUP' AND lm.source_id = sgm.group_id
ON CONFLICT (circle_id, user_id) DO NOTHING;

-- Ensure a legacy group creator always has an OWNER membership row.
INSERT INTO manacommunity.social_circle_member (
    circle_id, community_id, user_id, role_code, status, is_external,
    joined_at, created_at, updated_at, version
)
SELECT
    lm.circle_id,
    sg.community_id,
    sg.created_by,
    'OWNER',
    'ACTIVE',
    FALSE,
    COALESCE(sg.created_at, NOW()),
    COALESCE(sg.created_at, NOW()),
    COALESCE(sg.created_at, NOW()),
    0
FROM manacommunity.social_groups sg
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'SOCIAL_GROUP' AND lm.source_id = sg.id
WHERE NOT EXISTS (
    SELECT 1
    FROM manacommunity.social_circle_member scm
    WHERE scm.circle_id = lm.circle_id AND scm.user_id = sg.created_by
)
ON CONFLICT (circle_id, user_id) DO NOTHING;

-- If the creator already had a member row (for example role MEMBER), ensure
-- the migrated circle is not left without an owner.
UPDATE manacommunity.social_circle_member scm
SET role_code = 'OWNER', updated_at = NOW()
FROM manacommunity.social_groups sg
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'SOCIAL_GROUP' AND lm.source_id = sg.id
WHERE scm.circle_id = lm.circle_id
  AND scm.user_id = sg.created_by
  AND scm.role_code <> 'OWNER'
  AND NOT EXISTS (
      SELECT 1 FROM manacommunity.social_circle_member existing
      WHERE existing.circle_id = lm.circle_id AND existing.role_code = 'OWNER'
  );

-- ----------------------------------------------------------------------------
-- Backfill 5: invitations and join requests.
-- Raw legacy invitation tokens are never copied. Only 64-hex SHA-256 token
-- hashes are retained; pending legacy raw-token invitations are expired per D6.
-- ----------------------------------------------------------------------------
INSERT INTO manacommunity.social_circle_invitation (
    circle_id, community_id, invited_user_id, invited_phone,
    invited_by_user_id, token_hash, status, expires_at, created_at, version,
    legacy_source_system, legacy_source_id
)
SELECT
    lm.circle_id,
    kc.community_id,
    ki.invited_user_id,
    ki.invited_phone,
    ki.created_by,
    CASE
        WHEN ki.invite_token_hash ~* '^[0-9a-f]{64}$' THEN LOWER(ki.invite_token_hash)
        ELSE 'expired-legacy-invite-' || ki.id
    END,
    CASE
        WHEN UPPER(ki.status) = 'PENDING'
             AND ki.invite_token_hash !~* '^[0-9a-f]{64}$' THEN 'EXPIRED'
        WHEN UPPER(ki.status) IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'REVOKED')
            THEN UPPER(ki.status)
        ELSE 'EXPIRED'
    END,
    ki.expires_at,
    COALESCE(ki.created_at, NOW()),
    0,
    'KITTY_CIRCLE_INVITATION',
    ki.id
FROM manacommunity.kitty_circle_invitation ki
JOIN manacommunity.kitty_circle kc ON kc.id = ki.circle_id
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'KITTY_CIRCLE' AND lm.source_id = ki.circle_id
ON CONFLICT DO NOTHING;

INSERT INTO manacommunity.social_circle_join_request (
    circle_id, community_id, user_id, message, status,
    reviewed_by_user_id, reviewed_at, created_at, version,
    legacy_source_system, legacy_source_id
)
SELECT
    lm.circle_id,
    kc.community_id,
    kj.user_id,
    kj.request_message,
    CASE
        WHEN UPPER(kj.status) IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')
            THEN UPPER(kj.status)
        ELSE 'PENDING'
    END,
    kj.reviewed_by,
    kj.reviewed_at,
    COALESCE(kj.created_at, NOW()),
    0,
    'KITTY_CIRCLE_JOIN_REQUEST',
    kj.id
FROM manacommunity.kitty_circle_join_request kj
JOIN manacommunity.kitty_circle kc ON kc.id = kj.circle_id
JOIN manacommunity.social_circle_legacy_map lm
  ON lm.source_system = 'KITTY_CIRCLE' AND lm.source_id = kj.circle_id
ON CONFLICT DO NOTHING;

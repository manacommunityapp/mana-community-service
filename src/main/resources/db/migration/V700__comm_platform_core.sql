-- V700: Unified Mana Community Communication Platform Core Schema
-- Supports 1:1, Group, Community, School/College, Sports/Tournament, Event, Vendor/Customer,
-- Admin Broadcast, Inter-Community, Contextual Module Threads, and Saved Messages.

-- 1. Conversations
CREATE TABLE IF NOT EXISTS manacommunity.comm_conversation (
    id                   UUID PRIMARY KEY,
    legacy_id            BIGINT UNIQUE,
    community_id         BIGINT REFERENCES manacommunity.community(id) ON DELETE SET NULL,
    scope                VARCHAR(24) NOT NULL DEFAULT 'SINGLE_COMMUNITY',
    type                 VARCHAR(32) NOT NULL DEFAULT 'DIRECT',
    title                VARCHAR(200),
    description          TEXT,
    avatar_media_id      BIGINT,
    context_type         VARCHAR(48),
    context_id           VARCHAR(120),
    broadcast_only       BOOLEAN NOT NULL DEFAULT FALSE,
    is_encrypted         BOOLEAN NOT NULL DEFAULT FALSE,
    is_active            BOOLEAN NOT NULL DEFAULT TRUE,
    created_by           BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    last_message_id      UUID,
    last_message_seq     BIGINT NOT NULL DEFAULT 0,
    last_message_preview TEXT,
    last_message_at      TIMESTAMP,
    created_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_conv_community_active
    ON manacommunity.comm_conversation (community_id, is_active, last_message_at DESC);

CREATE INDEX IF NOT EXISTS idx_comm_conv_context
    ON manacommunity.comm_conversation (context_type, context_id)
    WHERE context_type IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_comm_conv_type_title
    ON manacommunity.comm_conversation (community_id, type, LOWER(TRIM(title)));

-- 2. Conversation Members & Per-User State (mute, archive, pin, read/delivered watermarks)
CREATE TABLE IF NOT EXISTS manacommunity.comm_conversation_member (
    id                 UUID PRIMARY KEY,
    conversation_id    UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id            BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    role               VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    is_muted           BOOLEAN NOT NULL DEFAULT FALSE,
    muted_until        TIMESTAMP,
    is_archived        BOOLEAN NOT NULL DEFAULT FALSE,
    is_pinned          BOOLEAN NOT NULL DEFAULT FALSE,
    is_active          BOOLEAN NOT NULL DEFAULT TRUE,
    last_delivered_seq BIGINT NOT NULL DEFAULT 0,
    last_read_seq      BIGINT NOT NULL DEFAULT 0,
    joined_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    left_at            TIMESTAMP,
    CONSTRAINT uq_comm_conv_member UNIQUE (conversation_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_member_user_active
    ON manacommunity.comm_conversation_member (user_id, is_active, is_archived, is_pinned);

CREATE INDEX IF NOT EXISTS idx_comm_member_conv_active
    ON manacommunity.comm_conversation_member (conversation_id, is_active);

-- 3. Transactional Conversation Sequence Generator (gap-free per-conversation ordering)
CREATE TABLE IF NOT EXISTS manacommunity.comm_conversation_sequence (
    conversation_id UUID PRIMARY KEY REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    next_seq        BIGINT NOT NULL DEFAULT 0,
    updated_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 4. Messages (Monthly Range-Partitioned by created_at)
CREATE TABLE IF NOT EXISTS manacommunity.comm_message (
    id                        UUID NOT NULL,
    created_at                TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    conversation_id           UUID NOT NULL,
    seq_no                    BIGINT NOT NULL,
    sender_id                 BIGINT NOT NULL,
    client_message_id         UUID,
    message_type              VARCHAR(24) NOT NULL DEFAULT 'TEXT',
    content                   TEXT,
    search_tsv                TSVECTOR,
    metadata_json             TEXT,
    reply_to_message_id       UUID,
    forwarded_from_message_id UUID,
    is_edited                 BOOLEAN NOT NULL DEFAULT FALSE,
    is_deleted                BOOLEAN NOT NULL DEFAULT FALSE,
    deleted_scope             VARCHAR(16),
    deleted_by                BIGINT,
    deleted_at                TIMESTAMP,
    is_pinned                 BOOLEAN NOT NULL DEFAULT FALSE,
    pinned_by                 BIGINT,
    pinned_at                 TIMESTAMP,
    edited_at                 TIMESTAMP,
    PRIMARY KEY (id, created_at)
) PARTITION BY RANGE (created_at);

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2026_12
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2026-12-01 00:00:00') TO ('2027-01-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_01
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-01-01 00:00:00') TO ('2027-02-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_02
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-02-01 00:00:00') TO ('2027-03-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_03
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-03-01 00:00:00') TO ('2027-04-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_04
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-04-01 00:00:00') TO ('2027-05-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_05
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-05-01 00:00:00') TO ('2027-06-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_2027_06
    PARTITION OF manacommunity.comm_message
    FOR VALUES FROM ('2027-06-01 00:00:00') TO ('2027-07-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_message_default
    PARTITION OF manacommunity.comm_message DEFAULT;

CREATE INDEX IF NOT EXISTS idx_comm_msg_conv_seq
    ON manacommunity.comm_message (conversation_id, seq_no DESC);

CREATE INDEX IF NOT EXISTS idx_comm_msg_idempotency
    ON manacommunity.comm_message (conversation_id, sender_id, client_message_id)
    WHERE client_message_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_comm_msg_pinned
    ON manacommunity.comm_message (conversation_id, is_pinned)
    WHERE is_pinned = TRUE AND is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_comm_msg_search_tsv
    ON manacommunity.comm_message USING GIN (search_tsv);

CREATE OR REPLACE FUNCTION manacommunity.comm_message_tsv_trigger()
RETURNS TRIGGER AS $$
BEGIN
    NEW.search_tsv := to_tsvector('english', COALESCE(NEW.content, ''));
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_comm_message_tsv ON manacommunity.comm_message;
CREATE TRIGGER trg_comm_message_tsv
    BEFORE INSERT OR UPDATE OF content ON manacommunity.comm_message
    FOR EACH ROW EXECUTE FUNCTION manacommunity.comm_message_tsv_trigger();

-- 5. Attachments
CREATE TABLE IF NOT EXISTS manacommunity.comm_attachment (
    id                 UUID PRIMARY KEY,
    message_id         UUID NOT NULL,
    message_created_at TIMESTAMP NOT NULL,
    conversation_id    UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    media_object_id    BIGINT,
    storage_key        VARCHAR(500) NOT NULL,
    thumbnail_key      VARCHAR(500),
    compressed_key     VARCHAR(500),
    file_name          VARCHAR(255),
    mime_type          VARCHAR(120) NOT NULL,
    size_bytes         BIGINT NOT NULL DEFAULT 0,
    duration_ms        INTEGER,
    width              INTEGER,
    height             INTEGER,
    waveform_json      TEXT,
    scan_status        VARCHAR(24) NOT NULL DEFAULT 'CLEAN',
    created_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_attach_msg
    ON manacommunity.comm_attachment (message_id);

CREATE INDEX IF NOT EXISTS idx_comm_attach_conv_mime
    ON manacommunity.comm_attachment (conversation_id, mime_type, created_at DESC);

-- 6. Delivery Receipts
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_delivery_receipt (
    id              UUID PRIMARY KEY,
    message_id      UUID NOT NULL,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    device_id       VARCHAR(128),
    delivered_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_delivery_receipt UNIQUE (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_delivery_msg
    ON manacommunity.comm_message_delivery_receipt (message_id);

-- 7. Read Receipts
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_read_receipt (
    id              UUID PRIMARY KEY,
    message_id      UUID NOT NULL,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    read_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_read_receipt UNIQUE (message_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_read_msg
    ON manacommunity.comm_message_read_receipt (message_id);

-- 8. Reactions
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_reaction (
    id              UUID PRIMARY KEY,
    message_id      UUID NOT NULL,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    emoji           VARCHAR(32) NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_msg_reaction UNIQUE (message_id, user_id, emoji)
);

CREATE INDEX IF NOT EXISTS idx_comm_reaction_msg
    ON manacommunity.comm_message_reaction (message_id);

-- 9. Edit History
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_edit_history (
    id               UUID PRIMARY KEY,
    message_id       UUID NOT NULL,
    conversation_id  UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    previous_content TEXT,
    edited_by        BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    edited_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_edit_hist_msg
    ON manacommunity.comm_message_edit_history (message_id, edited_at DESC);

-- 10. Mentions
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_mention (
    id                UUID PRIMARY KEY,
    message_id        UUID NOT NULL,
    conversation_id   UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    mentioned_user_id BIGINT REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    mention_type      VARCHAR(16) NOT NULL DEFAULT 'USER',
    offset_start      INTEGER,
    offset_length     INTEGER,
    created_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_mention_user
    ON manacommunity.comm_message_mention (mentioned_user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_comm_mention_msg
    ON manacommunity.comm_message_mention (message_id);

-- 11. Group Invitations
CREATE TABLE IF NOT EXISTS manacommunity.comm_group_invitation (
    id              UUID PRIMARY KEY,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    token_hash      VARCHAR(128) NOT NULL UNIQUE,
    invited_by      BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    invited_user_id BIGINT REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    max_uses        INTEGER,
    use_count       INTEGER NOT NULL DEFAULT 0,
    expires_at      TIMESTAMP,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_invite_conv
    ON manacommunity.comm_group_invitation (conversation_id, status);

-- 12. Device Sessions (Multi-device WS + Push Registration)
CREATE TABLE IF NOT EXISTS manacommunity.comm_device_session (
    id            UUID PRIMARY KEY,
    user_id       BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    device_id     VARCHAR(128) NOT NULL,
    platform      VARCHAR(16) NOT NULL,
    push_provider VARCHAR(16) NOT NULL DEFAULT 'EXPO',
    push_token    VARCHAR(512),
    app_version   VARCHAR(32),
    is_active     BOOLEAN NOT NULL DEFAULT TRUE,
    last_seen_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at    TIMESTAMP,
    created_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_device_user_device UNIQUE (user_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_device_user_active
    ON manacommunity.comm_device_session (user_id, is_active);

-- 13. Blocked Users
CREATE TABLE IF NOT EXISTS manacommunity.comm_blocked_user (
    id              UUID PRIMARY KEY,
    blocker_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    blocked_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    community_id    BIGINT,
    reason          VARCHAR(300),
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_blocked_pair UNIQUE (blocker_user_id, blocked_user_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_blocked_target
    ON manacommunity.comm_blocked_user (blocked_user_id);

-- 14. Message / Conversation Abuse Reports
CREATE TABLE IF NOT EXISTS manacommunity.comm_message_report (
    id               UUID PRIMARY KEY,
    message_id       UUID NOT NULL,
    conversation_id  UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    community_id     BIGINT,
    reporter_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    reason_code      VARCHAR(40) NOT NULL,
    details          VARCHAR(1000),
    status           VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    reviewed_by      BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    reviewed_at      TIMESTAMP,
    resolution_notes VARCHAR(1000),
    created_at       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_comm_report_comm_status
    ON manacommunity.comm_message_report (community_id, status, created_at DESC);

-- 15. User Chat & Privacy Preferences
CREATE TABLE IF NOT EXISTS manacommunity.comm_user_preference (
    user_id               BIGINT PRIMARY KEY REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    show_online_status    BOOLEAN NOT NULL DEFAULT TRUE,
    show_last_seen        BOOLEAN NOT NULL DEFAULT TRUE,
    send_read_receipts    BOOLEAN NOT NULL DEFAULT TRUE,
    media_auto_download   BOOLEAN NOT NULL DEFAULT TRUE,
    enter_to_send         BOOLEAN NOT NULL DEFAULT TRUE,
    quiet_hours_enabled   BOOLEAN NOT NULL DEFAULT FALSE,
    quiet_start           VARCHAR(8),
    quiet_end             VARCHAR(8),
    allow_non_contact_dm  BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at            TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 16. Transactional Outbox Events (Monthly Range-Partitioned by created_at)
CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event (
    id              UUID NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    aggregate_id    UUID NOT NULL,
    event_type      VARCHAR(64) NOT NULL,
    payload_json    TEXT NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count     INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP,
    published_at    TIMESTAMP,
    last_error      VARCHAR(500),
    PRIMARY KEY (id, created_at)
) PARTITION BY RANGE (created_at);

CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event_2026_12
    PARTITION OF manacommunity.comm_outbox_event
    FOR VALUES FROM ('2026-12-01 00:00:00') TO ('2027-01-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event_2027_01
    PARTITION OF manacommunity.comm_outbox_event
    FOR VALUES FROM ('2027-01-01 00:00:00') TO ('2027-02-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event_2027_02
    PARTITION OF manacommunity.comm_outbox_event
    FOR VALUES FROM ('2027-02-01 00:00:00') TO ('2027-03-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event_2027_03
    PARTITION OF manacommunity.comm_outbox_event
    FOR VALUES FROM ('2027-03-01 00:00:00') TO ('2027-04-01 00:00:00');

CREATE TABLE IF NOT EXISTS manacommunity.comm_outbox_event_default
    PARTITION OF manacommunity.comm_outbox_event DEFAULT;

CREATE INDEX IF NOT EXISTS idx_comm_outbox_pending
    ON manacommunity.comm_outbox_event (status, next_attempt_at, created_at)
    WHERE status = 'PENDING';

-- 17. Starred Messages (per-user bookmarks)
CREATE TABLE IF NOT EXISTS manacommunity.comm_starred_message (
    id              UUID PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    message_id      UUID NOT NULL,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_starred_user_msg UNIQUE (user_id, message_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_starred_user
    ON manacommunity.comm_starred_message (user_id, created_at DESC);

-- 18. Chat Poll Votes
CREATE TABLE IF NOT EXISTS manacommunity.comm_poll_vote (
    id              UUID PRIMARY KEY,
    message_id      UUID NOT NULL,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    option_id       VARCHAR(64) NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_poll_vote UNIQUE (message_id, user_id, option_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_poll_vote_msg
    ON manacommunity.comm_poll_vote (message_id);

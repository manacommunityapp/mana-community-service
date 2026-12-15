-- V201: Backend tables for Sports Matchmaking (Find Players) and Direct Messages
CREATE TABLE IF NOT EXISTS manacommunity.sports_matchmaking_profile (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    flat_no VARCHAR(80),
    bio TEXT,
    sports_json TEXT NOT NULL DEFAULT '[]',
    preferred_days_json TEXT NOT NULL DEFAULT '[]',
    preferred_time VARCHAR(32) NOT NULL DEFAULT 'FLEXIBLE',
    looking_for_partner BOOLEAN NOT NULL DEFAULT TRUE,
    playpal_ids_json TEXT NOT NULL DEFAULT '[]',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sports_matchmaking_comm_user UNIQUE (community_id, user_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.sports_direct_message (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    sender_name VARCHAR(200) NOT NULL,
    recipient_id BIGINT NOT NULL,
    recipient_name VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sports_dm_comm_users
    ON manacommunity.sports_direct_message (community_id, sender_id, recipient_id, created_at ASC);

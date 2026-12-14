-- V200: Enhance sports_fan_pick with optional prediction fields + add backend Dugout feed tables
ALTER TABLE manacommunity.sports_fan_pick
    ADD COLUMN IF NOT EXISTS player_pick VARCHAR(200),
    ADD COLUMN IF NOT EXISTS score_call VARCHAR(80),
    ADD COLUMN IF NOT EXISTS poll_answer VARCHAR(200);

CREATE TABLE IF NOT EXISTS manacommunity.sports_dugout_post (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    author_name VARCHAR(200) NOT NULL,
    post_type VARCHAR(32) NOT NULL DEFAULT 'DISCUSSION',
    sport VARCHAR(64) NOT NULL DEFAULT 'CRICKET',
    title VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    scorecard_json TEXT,
    tags_json TEXT,
    likes_count INT NOT NULL DEFAULT 0,
    comments_count INT NOT NULL DEFAULT 0,
    shares_count INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sports_dugout_post_comm_created
    ON manacommunity.sports_dugout_post (community_id, created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.sports_dugout_comment (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL REFERENCES manacommunity.sports_dugout_post(id) ON DELETE CASCADE,
    author_id BIGINT NOT NULL,
    author_name VARCHAR(200) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sports_dugout_comment_post
    ON manacommunity.sports_dugout_comment (post_id, created_at ASC);

CREATE TABLE IF NOT EXISTS manacommunity.sports_dugout_like (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL REFERENCES manacommunity.sports_dugout_post(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sports_dugout_like_post_user UNIQUE (post_id, user_id)
);

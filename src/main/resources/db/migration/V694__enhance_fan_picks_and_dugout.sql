-- V694: Ensure fan picks/stats/badges tables exist, add prediction/prize columns, and add Dugout feed tables
CREATE TABLE IF NOT EXISTS manacommunity.sports_fan_pick (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    match_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    picked_side VARCHAR(16) NOT NULL,
    picked_team_id BIGINT,
    picked_team_name VARCHAR(200),
    is_power_pick BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    points_awarded INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP,
    CONSTRAINT uq_sports_fan_pick_match_user UNIQUE (match_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_sports_fan_pick_community_user
    ON manacommunity.sports_fan_pick (community_id, user_id);

CREATE INDEX IF NOT EXISTS idx_sports_fan_pick_match
    ON manacommunity.sports_fan_pick (match_id);

CREATE TABLE IF NOT EXISTS manacommunity.sports_fan_stats (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    total_picks INT NOT NULL DEFAULT 0,
    correct_picks INT NOT NULL DEFAULT 0,
    power_picks_used INT NOT NULL DEFAULT 0,
    power_picks_won INT NOT NULL DEFAULT 0,
    total_points INT NOT NULL DEFAULT 0,
    current_streak INT NOT NULL DEFAULT 0,
    best_streak INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sports_fan_stats_comm_user UNIQUE (community_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_sports_fan_stats_leaderboard
    ON manacommunity.sports_fan_stats (community_id, total_points DESC);

CREATE TABLE IF NOT EXISTS manacommunity.sports_fan_badge (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    badge_code VARCHAR(64) NOT NULL,
    badge_name VARCHAR(120) NOT NULL,
    badge_description VARCHAR(300),
    badge_icon VARCHAR(32),
    rarity VARCHAR(20) NOT NULL DEFAULT 'common',
    earned_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sports_fan_badge_user_code UNIQUE (community_id, user_id, badge_code)
);

CREATE INDEX IF NOT EXISTS idx_sports_fan_badge_user
    ON manacommunity.sports_fan_badge (community_id, user_id);

ALTER TABLE manacommunity.sports_tournament
    ADD COLUMN IF NOT EXISTS total_prize_pool NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS prize_breakdown_json TEXT;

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

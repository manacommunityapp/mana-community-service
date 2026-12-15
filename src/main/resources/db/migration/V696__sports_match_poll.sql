-- V696: Structured match-attached polls and votes for Fan Picks
CREATE TABLE IF NOT EXISTS manacommunity.sports_match_poll (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    match_id BIGINT NOT NULL UNIQUE,
    question VARCHAR(255) NOT NULL,
    options_json TEXT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sports_match_poll_comm
    ON manacommunity.sports_match_poll (community_id);

CREATE TABLE IF NOT EXISTS manacommunity.sports_match_poll_vote (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    match_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    selected_option VARCHAR(200) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sports_match_poll_vote_match_user UNIQUE (match_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_sports_match_poll_vote_match
    ON manacommunity.sports_match_poll_vote (match_id);

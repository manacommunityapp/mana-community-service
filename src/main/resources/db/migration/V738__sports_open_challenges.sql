-- Community open challenges in Mana Sports: a resident posts a friendly match ("2v2 doubles,
-- clubhouse court, 6:30 PM") and another resident accepts it. Previously the app kept these only
-- in memory on one phone.
CREATE TABLE IF NOT EXISTS sports_open_challenge (
    id                 BIGSERIAL PRIMARY KEY,
    community_id       BIGINT       NOT NULL,
    sport              VARCHAR(30)  NOT NULL,
    title              VARCHAR(150) NOT NULL,
    format             VARCHAR(60)  NOT NULL,
    venue              VARCHAR(150),
    scheduled_time     VARCHAR(60),
    notes              VARCHAR(500),
    creator_user_id    BIGINT       NOT NULL,
    creator_name       VARCHAR(150),
    creator_flat       VARCHAR(40),
    status             VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    challenger_user_id BIGINT,
    challenger_name    VARCHAR(150),
    challenger_flat    VARCHAR(40),
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_sports_open_challenge_community_status
    ON sports_open_challenge(community_id, status, created_at DESC);

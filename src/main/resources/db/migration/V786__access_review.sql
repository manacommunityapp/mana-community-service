-- Administrators going through who holds which role, and what they decided about each.
CREATE TABLE IF NOT EXISTS access_review (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT    NOT NULL,
    -- Null when the schedule started it.
    started_by   BIGINT,
    started_at   TIMESTAMP NOT NULL,
    due_on       DATE      NOT NULL,
    reminders    INT       NOT NULL DEFAULT 0,
    finished_by  BIGINT,
    finished_at  TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_access_review_community ON access_review (community_id, started_at);
CREATE UNIQUE INDEX IF NOT EXISTS uq_access_review_open ON access_review (community_id) WHERE finished_at IS NULL;

CREATE TABLE IF NOT EXISTS access_review_item (
    id         BIGSERIAL PRIMARY KEY,
    review_id  BIGINT NOT NULL REFERENCES access_review (id) ON DELETE CASCADE,
    person_id  BIGINT NOT NULL,
    -- Null for the permissions given to the person individually.
    role_name  VARCHAR(255),
    decision   VARCHAR(10),
    decided_by BIGINT,
    decided_at TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_access_review_item_review ON access_review_item (review_id);

-- Societies whose reviews start by themselves.
CREATE TABLE IF NOT EXISTS access_review_schedule (
    community_id BIGINT PRIMARY KEY,
    every_months INT  NOT NULL,
    next_on      DATE NOT NULL
);

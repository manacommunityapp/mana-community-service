-- Joining a society with its invite code: the request waits for that society's admin to approve it.
CREATE TABLE IF NOT EXISTS community_join_request (
    id            BIGSERIAL    PRIMARY KEY,
    community_id  BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    flat_no       VARCHAR(30),
    block         VARCHAR(30),
    note          VARCHAR(300),
    status        VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    decided_by    BIGINT,
    decided_at    TIMESTAMP,
    reason        VARCHAR(300),
    created_at    TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_join_request_community ON community_join_request(community_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_join_request_pending ON community_join_request(community_id, user_id) WHERE status = 'PENDING';

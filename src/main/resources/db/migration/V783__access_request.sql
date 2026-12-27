-- A person asking for a role in their society, and what an administrator decided.
CREATE TABLE IF NOT EXISTS access_request (
    id            BIGSERIAL PRIMARY KEY,
    community_id  BIGINT       NOT NULL,
    person_id     BIGINT       NOT NULL,
    role_name     VARCHAR(255) NOT NULL,
    reason        VARCHAR(500) NOT NULL,
    status        VARCHAR(20)  NOT NULL,
    asked_at      TIMESTAMP    NOT NULL,
    decided_by    BIGINT,
    decided_at    TIMESTAMP,
    decision_note VARCHAR(500)
);
CREATE INDEX IF NOT EXISTS idx_access_request_community ON access_request (community_id, status, asked_at);
CREATE INDEX IF NOT EXISTS idx_access_request_person ON access_request (person_id, asked_at);
-- One open request for each role, however often the button is pressed.
CREATE UNIQUE INDEX IF NOT EXISTS uq_access_request_open
    ON access_request (community_id, person_id, role_name) WHERE status = 'PENDING';

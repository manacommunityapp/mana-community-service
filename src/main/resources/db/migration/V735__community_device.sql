-- Society tablets other than gate tablets: the clubhouse counter and lobby displays.
-- Each one waits for an admin's approval (PENDING), and can be blocked if lost.
-- A lobby display runs signed out, so it proves itself with a secret it received at
-- registration; only the secret's SHA-256 hash is kept here.
CREATE TABLE IF NOT EXISTS manacommunity.community_device (
    id                 BIGSERIAL    PRIMARY KEY,
    community_id       BIGINT       NOT NULL REFERENCES manacommunity.community(id) ON DELETE CASCADE,
    device_id          VARCHAR(100) NOT NULL,
    kind               VARCHAR(30)  NOT NULL,
    label              VARCHAR(100) NOT NULL,
    status             VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    secret_hash        VARCHAR(64)  NOT NULL,
    registered_by      BIGINT,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    status_changed_at  TIMESTAMP,
    status_changed_by  BIGINT,
    last_seen_at       TIMESTAMP,
    CONSTRAINT uq_community_device UNIQUE (community_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_community_device_device_id
    ON manacommunity.community_device(device_id);

-- Who changed which role, or whose, and exactly what was added and removed. Rows are only ever added.
CREATE TABLE IF NOT EXISTS role_change (
    id           BIGSERIAL PRIMARY KEY,
    -- Empty for the shared templates every society starts from.
    community_id BIGINT,
    kind         VARCHAR(40)  NOT NULL,
    role_name    VARCHAR(255),
    person_id    BIGINT,
    -- One name per line, with a line break before the first and after the last.
    added        TEXT,
    removed      TEXT,
    -- Empty when nobody was signed in.
    changed_by   BIGINT,
    changed_at   TIMESTAMP    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_role_change_community ON role_change (community_id, changed_at);

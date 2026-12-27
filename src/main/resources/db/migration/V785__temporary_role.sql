-- A role a person holds only between two moments. The account's own roles are left alone.
CREATE TABLE IF NOT EXISTS temporary_role (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT       NOT NULL,
    person_id    BIGINT       NOT NULL,
    role_name    VARCHAR(255) NOT NULL,
    starts_at    TIMESTAMP    NOT NULL,
    -- The first moment the role no longer applies, whether or not the row has been closed by then.
    ends_at      TIMESTAMP    NOT NULL,
    given_by     BIGINT,
    given_at     TIMESTAMP    NOT NULL,
    reminded_at  TIMESTAMP,
    -- Set when it was ended by hand, ran out, or became permanent.
    closed_at    TIMESTAMP,
    CONSTRAINT ck_temporary_role_period CHECK (ends_at > starts_at)
);
CREATE INDEX IF NOT EXISTS idx_temporary_role_person ON temporary_role (person_id) WHERE closed_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_temporary_role_ends ON temporary_role (ends_at) WHERE closed_at IS NULL;
-- One open grant for each role; a longer or shorter one changes it.
CREATE UNIQUE INDEX IF NOT EXISTS uq_temporary_role_open
    ON temporary_role (community_id, person_id, role_name) WHERE closed_at IS NULL;

-- The last day of a temporary role: in the history, and as asked for or decided on a request.
ALTER TABLE role_change ADD COLUMN IF NOT EXISTS until_date DATE;
ALTER TABLE access_request ADD COLUMN IF NOT EXISTS until_date DATE;

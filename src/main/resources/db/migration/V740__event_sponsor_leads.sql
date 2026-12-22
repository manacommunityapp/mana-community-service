-- Sponsor stalls at community events: each sponsor gets a QR code for its stall; an attendee who scans it
-- chooses whether to share their phone number with that sponsor. One lead per attendee per sponsor.
CREATE TABLE IF NOT EXISTS event_sponsor_stall_code (
    sponsor_id  BIGINT       PRIMARY KEY,
    code        VARCHAR(40)  NOT NULL UNIQUE,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS event_sponsor_lead (
    id              BIGSERIAL    PRIMARY KEY,
    sponsor_id      BIGINT       NOT NULL,
    event_id        BIGINT,
    community_id    BIGINT       NOT NULL,
    user_id         BIGINT       NOT NULL,
    name            VARCHAR(150) NOT NULL,
    phone           VARCHAR(20),
    shared_contact  BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_event_sponsor_lead UNIQUE (sponsor_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_event_sponsor_lead_sponsor ON event_sponsor_lead(sponsor_id, created_at);

-- Split an expense among neighbours or flatmates (replaces the demo-only /api/v1/split endpoints).
-- Members are names, optionally linked to a resident of the same society; the creator marks shares received.
CREATE TABLE IF NOT EXISTS split_bill (
    id            BIGSERIAL     PRIMARY KEY,
    community_id  BIGINT,
    created_by    BIGINT        NOT NULL,
    creator_name  VARCHAR(150)  NOT NULL,
    title         VARCHAR(150)  NOT NULL,
    description   VARCHAR(500),
    total_amount  NUMERIC(12, 2) NOT NULL,
    split_type    VARCHAR(20)   NOT NULL,
    category      VARCHAR(20)   NOT NULL,
    payee_vpa     VARCHAR(100),
    created_at    TIMESTAMP     NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_split_bill_creator ON split_bill(created_by, created_at);

CREATE TABLE IF NOT EXISTS split_bill_member (
    id              BIGSERIAL     PRIMARY KEY,
    split_id        BIGINT        NOT NULL REFERENCES split_bill(id) ON DELETE CASCADE,
    member_user_id  BIGINT,
    name            VARCHAR(150)  NOT NULL,
    flat            VARCHAR(30),
    share_amount    NUMERIC(12, 2) NOT NULL,
    status          VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    paid_at         TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_split_bill_member_split ON split_bill_member(split_id);
CREATE INDEX IF NOT EXISTS idx_split_bill_member_user ON split_bill_member(member_user_id);

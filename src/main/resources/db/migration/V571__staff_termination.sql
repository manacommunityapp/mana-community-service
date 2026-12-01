CREATE TABLE IF NOT EXISTS staff_termination_request (
    id                      BIGSERIAL PRIMARY KEY,
    staff_id                BIGINT         NOT NULL,
    community_id            BIGINT         NOT NULL,
    reason                  VARCHAR(1000),
    effective_date          DATE           NOT NULL,
    notice_served           BOOLEAN        NOT NULL DEFAULT FALSE,
    initiated_by            BIGINT,
    status                  VARCHAR(30)    NOT NULL DEFAULT 'DRAFT',
    final_settlement_amount DECIMAL(14, 2),
    created_at              TIMESTAMP      NOT NULL DEFAULT NOW(),
    completed_at            TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_str_staff     ON staff_termination_request (staff_id);
CREATE INDEX IF NOT EXISTS idx_str_community ON staff_termination_request (community_id, status);

CREATE TABLE IF NOT EXISTS staff_termination_step (
    id           BIGSERIAL PRIMARY KEY,
    request_id   BIGINT      NOT NULL,
    step_type    VARCHAR(30) NOT NULL,
    status       VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    notes        VARCHAR(1000),
    completed_by BIGINT,
    completed_at TIMESTAMP,

    CONSTRAINT uk_step_type UNIQUE (request_id, step_type)
);

CREATE INDEX IF NOT EXISTS idx_sts_request ON staff_termination_step (request_id);

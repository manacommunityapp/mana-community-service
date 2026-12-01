CREATE TABLE IF NOT EXISTS staff_replacement_offer (
    id                  BIGSERIAL PRIMARY KEY,
    leave_request_id    BIGINT       NOT NULL,
    absent_staff_id     BIGINT       NOT NULL,
    offered_to_staff_id BIGINT       NOT NULL,
    community_id        BIGINT       NOT NULL,
    shift_date          DATE         NOT NULL,
    shift_definition_id BIGINT,
    status              VARCHAR(30)  NOT NULL DEFAULT 'PENDING',
    offered_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    responded_at        TIMESTAMP,
    escalated_at        TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_sro_leave_request ON staff_replacement_offer (leave_request_id);
CREATE INDEX IF NOT EXISTS idx_sro_staff         ON staff_replacement_offer (offered_to_staff_id, status);

CREATE TABLE IF NOT EXISTS staff_replacement_offer (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    leave_request_id     BIGINT       NOT NULL,
    absent_staff_id      BIGINT       NOT NULL,
    offered_to_staff_id  BIGINT       NOT NULL,
    community_id         BIGINT       NOT NULL,
    shift_date           DATE         NOT NULL,
    shift_definition_id  BIGINT,
    status               VARCHAR(30)  NOT NULL DEFAULT 'PENDING',
    offered_at           DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    responded_at         DATETIME(6),
    escalated_at         DATETIME(6),

    INDEX idx_sro_leave_request (leave_request_id),
    INDEX idx_sro_staff         (offered_to_staff_id, status)
);

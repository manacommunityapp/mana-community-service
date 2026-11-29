CREATE TABLE IF NOT EXISTS staff_termination_request (
    id                       BIGINT AUTO_INCREMENT PRIMARY KEY,
    staff_id                 BIGINT         NOT NULL,
    community_id             BIGINT         NOT NULL,
    reason                   VARCHAR(1000),
    effective_date           DATE           NOT NULL,
    notice_served            BOOLEAN        NOT NULL DEFAULT FALSE,
    initiated_by             BIGINT,
    status                   VARCHAR(30)    NOT NULL DEFAULT 'DRAFT',
    final_settlement_amount  DECIMAL(14, 2),
    created_at               DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at             DATETIME(6),

    INDEX idx_str_staff      (staff_id),
    INDEX idx_str_community  (community_id, status)
);

CREATE TABLE IF NOT EXISTS staff_termination_step (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    request_id    BIGINT      NOT NULL,
    step_type     VARCHAR(30) NOT NULL,
    status        VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    notes         VARCHAR(1000),
    completed_by  BIGINT,
    completed_at  DATETIME(6),

    INDEX idx_sts_request (request_id),
    CONSTRAINT uk_step_type UNIQUE (request_id, step_type)
);

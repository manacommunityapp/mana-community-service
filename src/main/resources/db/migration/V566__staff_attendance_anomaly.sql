CREATE TABLE IF NOT EXISTS staff_attendance_anomaly (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    staff_id             BIGINT       NOT NULL,
    community_id         BIGINT       NOT NULL,
    anomaly_type         VARCHAR(50)  NOT NULL,
    severity             VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',
    details              VARCHAR(1000),
    attendance_punch_id  BIGINT,
    status               VARCHAR(20)  NOT NULL DEFAULT 'FLAGGED',
    flagged_at           DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_at          DATETIME(6),
    reviewed_by          BIGINT,

    INDEX idx_saa_community_status (community_id, status),
    INDEX idx_saa_staff            (staff_id),
    INDEX idx_saa_type             (staff_id, anomaly_type)
);

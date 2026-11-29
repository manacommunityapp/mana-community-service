CREATE TABLE IF NOT EXISTS staff_document (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    staff_id                BIGINT       NOT NULL,
    community_id            BIGINT       NOT NULL,
    document_type           VARCHAR(40)  NOT NULL,
    issued_date             DATE,
    expiry_date             DATE,
    verified_by             BIGINT,
    verified_at             DATETIME(6),
    document_url            VARCHAR(500),
    status                  VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    uploaded_at             DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expiry_alert_sent_30d   BOOLEAN      NOT NULL DEFAULT FALSE,
    expiry_alert_sent_7d    BOOLEAN      NOT NULL DEFAULT FALSE,

    INDEX idx_sd_staff          (staff_id, status),
    INDEX idx_sd_expiry         (expiry_date, status),
    INDEX idx_sd_type_staff     (staff_id, document_type, status)
);

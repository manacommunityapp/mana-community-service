-- Shift punch-to-status mapping
CREATE TABLE IF NOT EXISTS staff_shift_definition (
    id                        BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id              BIGINT       NOT NULL,
    name                      VARCHAR(100) NOT NULL,
    shift_start               TIME         NOT NULL,
    shift_end                 TIME         NOT NULL,
    duration_hours            DECIMAL(4,1) NOT NULL DEFAULT 8.0,
    late_threshold_minutes    INT          NOT NULL DEFAULT 15,
    absent_threshold_minutes  INT          NOT NULL DEFAULT 120,
    is_active                 BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at                DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    INDEX idx_ssd_community (community_id)
);

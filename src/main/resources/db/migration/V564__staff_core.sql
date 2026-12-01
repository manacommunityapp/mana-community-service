-- Staff member and multi-site assignment
CREATE TABLE IF NOT EXISTS staff_member (
    id                         BIGSERIAL PRIMARY KEY,
    community_id               BIGINT       NOT NULL,
    full_name                  VARCHAR(200) NOT NULL,
    phone                      VARCHAR(20)  NOT NULL,
    email                      VARCHAR(200),
    employee_code              VARCHAR(50)  NOT NULL,
    category                   VARCHAR(40)  NOT NULL,
    status                     VARCHAR(30)  NOT NULL DEFAULT 'ACTIVE',
    hire_date                  DATE,
    -- guard
    license_number             VARCHAR(100),
    weapon_permit              BOOLEAN      NOT NULL DEFAULT FALSE,
    assigned_gate              VARCHAR(100),
    patrol_route               VARCHAR(500),
    police_verification_status VARCHAR(20),
    -- housekeeping
    assigned_blocks            VARCHAR(500),
    cleaning_schedule          VARCHAR(200),
    supply_kit                 VARCHAR(200),
    -- maintenance
    skillset                   VARCHAR(500),
    tools_issued               VARCHAR(500),
    complaint_queue_id         BIGINT,
    -- vendor deployed
    vendor_id                  BIGINT,
    vendor_contract_ref        VARCHAR(100),
    billable_rate              DECIMAL(12, 2),
    replacement_policy         VARCHAR(100),
    created_at                 TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at                 TIMESTAMP    NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_staff_code UNIQUE (employee_code)
);

CREATE INDEX IF NOT EXISTS idx_staff_community ON staff_member (community_id);
CREATE INDEX IF NOT EXISTS idx_staff_category  ON staff_member (community_id, category);
CREATE INDEX IF NOT EXISTS idx_staff_vendor    ON staff_member (vendor_id);

CREATE TABLE IF NOT EXISTS staff_assignment (
    id                  BIGSERIAL PRIMARY KEY,
    staff_id            BIGINT       NOT NULL,
    community_id        BIGINT       NOT NULL,
    role                VARCHAR(100),
    shift_definition_id BIGINT,
    start_date          DATE         NOT NULL,
    end_date            DATE,
    is_primary          BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_sa_staff     ON staff_assignment (staff_id);
CREATE INDEX IF NOT EXISTS idx_sa_community ON staff_assignment (community_id);
CREATE INDEX IF NOT EXISTS idx_sa_active    ON staff_assignment (staff_id, is_active);

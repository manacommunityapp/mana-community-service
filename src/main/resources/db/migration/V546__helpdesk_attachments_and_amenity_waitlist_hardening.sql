-- Migration V546: Create tables for Amenity Booking & Helpdesk SLA/Dispatch,
-- plus attachment URLs and waitlist lookup index.

-- 1. Amenity Booking Tables

CREATE TABLE IF NOT EXISTS facilities (
    id                             BIGSERIAL PRIMARY KEY,
    community_id                   BIGINT NOT NULL,
    facility_code                  VARCHAR(40) NOT NULL,
    name                           VARCHAR(120) NOT NULL,
    description                    VARCHAR(500),
    facility_type                  VARCHAR(40) NOT NULL,
    capacity                       INTEGER,
    slot_duration_minutes          INTEGER NOT NULL DEFAULT 60,
    open_hour                      INTEGER NOT NULL DEFAULT 6,
    close_hour                     INTEGER NOT NULL DEFAULT 22,
    peak_start_hour                INTEGER DEFAULT 6,
    peak_end_hour                  INTEGER DEFAULT 10,
    hourly_rate                    NUMERIC(10, 2) DEFAULT 0.00,
    max_bookings_per_flat_per_week INTEGER NOT NULL DEFAULT 3,
    max_concurrent_peak_bookings   INTEGER NOT NULL DEFAULT 1,
    advance_booking_days           INTEGER NOT NULL DEFAULT 7,
    cancellation_cutoff_hours      INTEGER NOT NULL DEFAULT 2,
    linked_resource_id             BIGINT,
    active                         BOOLEAN NOT NULL DEFAULT TRUE,
    created_at                     TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at                     TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by                     BIGINT,
    updated_by                     BIGINT,
    CONSTRAINT uq_facility_code UNIQUE (community_id, facility_code)
);

CREATE INDEX IF NOT EXISTS idx_facilities_community ON facilities (community_id);

CREATE TABLE IF NOT EXISTS facility_slots (
    id                    BIGSERIAL PRIMARY KEY,
    facility_id           BIGINT NOT NULL,
    community_id          BIGINT NOT NULL,
    slot_date             DATE NOT NULL,
    start_time            TIME NOT NULL,
    end_time              TIME NOT NULL,
    status                VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    booked_by_resident_id BIGINT,
    booked_by_flat_no     VARCHAR(20),
    booking_reference     VARCHAR(40),
    is_peak_hour          BOOLEAN NOT NULL DEFAULT FALSE,
    capacity              INTEGER NOT NULL DEFAULT 1,
    booked_count          INTEGER NOT NULL DEFAULT 0,
    version               BIGINT DEFAULT 0,
    CONSTRAINT uq_slot UNIQUE (facility_id, slot_date, start_time)
);

CREATE INDEX IF NOT EXISTS idx_slot_lookup
    ON facility_slots (facility_id, slot_date, status);

CREATE INDEX IF NOT EXISTS idx_facility_slots_waitlist_lookup
    ON facility_slots (facility_id, slot_date, status);

CREATE TABLE IF NOT EXISTS booking_waitlist (
    id               BIGSERIAL PRIMARY KEY,
    slot_id          BIGINT NOT NULL,
    facility_id      BIGINT NOT NULL,
    community_id     BIGINT NOT NULL,
    resident_id      BIGINT NOT NULL,
    flat_no          VARCHAR(20),
    position         INTEGER NOT NULL,
    status           VARCHAR(20) NOT NULL DEFAULT 'WAITING',
    offered_at       TIMESTAMP WITH TIME ZONE,
    offer_expires_at TIMESTAMP WITH TIME ZONE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_waitlist_slot
    ON booking_waitlist (slot_id, position);

CREATE INDEX IF NOT EXISTS idx_waitlist_resident
    ON booking_waitlist (resident_id);

CREATE TABLE IF NOT EXISTS flat_booking_quotas (
    id                   BIGSERIAL PRIMARY KEY,
    community_id         BIGINT NOT NULL,
    flat_no              VARCHAR(20) NOT NULL,
    facility_id          BIGINT NOT NULL,
    week_start           DATE NOT NULL,
    bookings_used        INTEGER NOT NULL DEFAULT 0,
    active_peak_bookings INTEGER NOT NULL DEFAULT 0,
    version              BIGINT DEFAULT 0,
    CONSTRAINT uq_flat_quota UNIQUE (community_id, flat_no, facility_id, week_start)
);

CREATE INDEX IF NOT EXISTS idx_flat_booking_quotas_lookup
    ON flat_booking_quotas (community_id, flat_no, facility_id, week_start);

-- 2. Helpdesk SLA Escalation & Smart Dispatch Tables

CREATE TABLE IF NOT EXISTS helpdesk_tickets (
    id                     BIGSERIAL PRIMARY KEY,
    community_id           BIGINT NOT NULL,
    resident_id            BIGINT NOT NULL,
    flat_no                VARCHAR(20),
    tower                  VARCHAR(20),
    title                  VARCHAR(200) NOT NULL,
    description            VARCHAR(2000),
    category               VARCHAR(40) NOT NULL,
    priority               VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    status                 VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    escalation_level       INTEGER NOT NULL DEFAULT 0,
    sla_minutes            INTEGER NOT NULL DEFAULT 120,
    sla_deadline           TIMESTAMP WITH TIME ZONE,
    sla_paused             BOOLEAN NOT NULL DEFAULT FALSE,
    sla_elapsed_minutes    INTEGER NOT NULL DEFAULT 0,
    sla_pause_start        TIMESTAMP WITH TIME ZONE,
    parent_incident_id     BIGINT,
    is_parent_incident     BOOLEAN NOT NULL DEFAULT FALSE,
    child_count            INTEGER NOT NULL DEFAULT 0,
    assigned_technician_id BIGINT,
    resolved_at            TIMESTAMP WITH TIME ZONE,
    resolution_notes       VARCHAR(1000),
    attachment_urls        TEXT,
    created_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMP NOT NULL DEFAULT NOW(),
    created_by             BIGINT,
    updated_by             BIGINT
);

CREATE INDEX IF NOT EXISTS idx_ticket_community_status
    ON helpdesk_tickets (community_id, status);

CREATE INDEX IF NOT EXISTS idx_ticket_parent
    ON helpdesk_tickets (parent_incident_id);

CREATE INDEX IF NOT EXISTS idx_ticket_assignee
    ON helpdesk_tickets (assigned_technician_id);

ALTER TABLE helpdesk_tickets
    ADD COLUMN IF NOT EXISTS attachment_urls TEXT;

CREATE TABLE IF NOT EXISTS escalation_rules (
    id                     BIGSERIAL PRIMARY KEY,
    community_id           BIGINT NOT NULL,
    category               VARCHAR(40) NOT NULL,
    escalation_level       INTEGER NOT NULL,
    escalate_after_minutes INTEGER NOT NULL,
    escalate_to_role       VARCHAR(40) NOT NULL,
    pause_during_off_hours BOOLEAN NOT NULL DEFAULT FALSE,
    off_hours_start        INTEGER DEFAULT 22,
    off_hours_end          INTEGER DEFAULT 7,
    active                 BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_escalation_rule UNIQUE (community_id, category, escalation_level)
);

CREATE INDEX IF NOT EXISTS idx_escalation_rules_lookup
    ON escalation_rules (community_id, category, escalation_level);

CREATE TABLE IF NOT EXISTS technicians (
    id                     BIGSERIAL PRIMARY KEY,
    community_id           BIGINT NOT NULL,
    name                   VARCHAR(100) NOT NULL,
    phone                  VARCHAR(15),
    primary_skill          VARCHAR(40) NOT NULL,
    secondary_skills       VARCHAR(200),
    current_tower          VARCHAR(20),
    shift_start            TIME NOT NULL DEFAULT '08:00:00',
    shift_end              TIME NOT NULL DEFAULT '18:00:00',
    active_ticket_count    INTEGER NOT NULL DEFAULT 0,
    max_concurrent_tickets INTEGER NOT NULL DEFAULT 5,
    is_available           BOOLEAN NOT NULL DEFAULT TRUE,
    active                 BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_technicians_community
    ON technicians (community_id);

CREATE TABLE IF NOT EXISTS tower_distances (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    tower_a      VARCHAR(20) NOT NULL,
    tower_b      VARCHAR(20) NOT NULL,
    walk_minutes INTEGER NOT NULL,
    CONSTRAINT uq_tower_pair UNIQUE (community_id, tower_a, tower_b)
);

CREATE INDEX IF NOT EXISTS idx_tower_distances_lookup
    ON tower_distances (community_id, tower_a, tower_b);

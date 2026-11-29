-- Migration V546: Create tables and columns for Amenity Booking & Helpdesk SLA/Dispatch,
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

ALTER TABLE facilities
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS facility_code VARCHAR(40),
    ADD COLUMN IF NOT EXISTS name VARCHAR(120),
    ADD COLUMN IF NOT EXISTS description VARCHAR(500),
    ADD COLUMN IF NOT EXISTS facility_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS capacity INTEGER,
    ADD COLUMN IF NOT EXISTS slot_duration_minutes INTEGER DEFAULT 60,
    ADD COLUMN IF NOT EXISTS open_hour INTEGER DEFAULT 6,
    ADD COLUMN IF NOT EXISTS close_hour INTEGER DEFAULT 22,
    ADD COLUMN IF NOT EXISTS peak_start_hour INTEGER DEFAULT 6,
    ADD COLUMN IF NOT EXISTS peak_end_hour INTEGER DEFAULT 10,
    ADD COLUMN IF NOT EXISTS hourly_rate NUMERIC(10, 2) DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS max_bookings_per_flat_per_week INTEGER DEFAULT 3,
    ADD COLUMN IF NOT EXISTS max_concurrent_peak_bookings INTEGER DEFAULT 1,
    ADD COLUMN IF NOT EXISTS advance_booking_days INTEGER DEFAULT 7,
    ADD COLUMN IF NOT EXISTS cancellation_cutoff_hours INTEGER DEFAULT 2,
    ADD COLUMN IF NOT EXISTS linked_resource_id BIGINT,
    ADD COLUMN IF NOT EXISTS active BOOLEAN DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS created_by BIGINT,
    ADD COLUMN IF NOT EXISTS updated_by BIGINT;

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

ALTER TABLE facility_slots
    ADD COLUMN IF NOT EXISTS facility_id BIGINT,
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS slot_date DATE,
    ADD COLUMN IF NOT EXISTS start_time TIME,
    ADD COLUMN IF NOT EXISTS end_time TIME,
    ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'AVAILABLE',
    ADD COLUMN IF NOT EXISTS booked_by_resident_id BIGINT,
    ADD COLUMN IF NOT EXISTS booked_by_flat_no VARCHAR(20),
    ADD COLUMN IF NOT EXISTS booking_reference VARCHAR(40),
    ADD COLUMN IF NOT EXISTS is_peak_hour BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS capacity INTEGER DEFAULT 1,
    ADD COLUMN IF NOT EXISTS booked_count INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_slot_lookup
    ON facility_slots (facility_id, slot_date, status);

CREATE INDEX IF NOT EXISTS idx_facility_slots_waitlist_lookup
    ON facility_slots (facility_id, slot_date, status);

CREATE TABLE IF NOT EXISTS booking_waitlist (
    id                   BIGSERIAL PRIMARY KEY,
    slot_id              BIGINT,
    facility_id          BIGINT,
    community_id         BIGINT NOT NULL,
    resident_id          BIGINT,
    flat_no              VARCHAR(20),
    position             INTEGER NOT NULL,
    status               VARCHAR(20) NOT NULL DEFAULT 'WAITING',
    offered_at           TIMESTAMP WITH TIME ZONE,
    offer_expires_at     TIMESTAMP WITH TIME ZONE,
    resource_id          BIGINT,
    user_id              BIGINT,
    requested_date       DATE,
    requested_start_time TIME,
    requested_end_time   TIME,
    notified_at          TIMESTAMP,
    expires_at           TIMESTAMP,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP
);

ALTER TABLE booking_waitlist
    ADD COLUMN IF NOT EXISTS slot_id BIGINT,
    ADD COLUMN IF NOT EXISTS facility_id BIGINT,
    ADD COLUMN IF NOT EXISTS resident_id BIGINT,
    ADD COLUMN IF NOT EXISTS flat_no VARCHAR(20),
    ADD COLUMN IF NOT EXISTS position INTEGER,
    ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'WAITING',
    ADD COLUMN IF NOT EXISTS offered_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS offer_expires_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS resource_id BIGINT,
    ADD COLUMN IF NOT EXISTS user_id BIGINT,
    ADD COLUMN IF NOT EXISTS requested_date DATE,
    ADD COLUMN IF NOT EXISTS requested_start_time TIME,
    ADD COLUMN IF NOT EXISTS requested_end_time TIME,
    ADD COLUMN IF NOT EXISTS notified_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS expires_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP;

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

ALTER TABLE flat_booking_quotas
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS flat_no VARCHAR(20),
    ADD COLUMN IF NOT EXISTS facility_id BIGINT,
    ADD COLUMN IF NOT EXISTS week_start DATE,
    ADD COLUMN IF NOT EXISTS bookings_used INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS active_peak_bookings INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS version BIGINT DEFAULT 0;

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

ALTER TABLE helpdesk_tickets
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS resident_id BIGINT,
    ADD COLUMN IF NOT EXISTS flat_no VARCHAR(20),
    ADD COLUMN IF NOT EXISTS tower VARCHAR(20),
    ADD COLUMN IF NOT EXISTS title VARCHAR(200),
    ADD COLUMN IF NOT EXISTS description VARCHAR(2000),
    ADD COLUMN IF NOT EXISTS category VARCHAR(40),
    ADD COLUMN IF NOT EXISTS priority VARCHAR(20) DEFAULT 'MEDIUM',
    ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'OPEN',
    ADD COLUMN IF NOT EXISTS escalation_level INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS sla_minutes INTEGER DEFAULT 120,
    ADD COLUMN IF NOT EXISTS sla_deadline TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS sla_paused BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS sla_elapsed_minutes INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS sla_pause_start TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS parent_incident_id BIGINT,
    ADD COLUMN IF NOT EXISTS is_parent_incident BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS child_count INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS assigned_technician_id BIGINT,
    ADD COLUMN IF NOT EXISTS resolved_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS resolution_notes VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS attachment_urls TEXT,
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMP DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS created_by BIGINT,
    ADD COLUMN IF NOT EXISTS updated_by BIGINT;

CREATE INDEX IF NOT EXISTS idx_ticket_community_status
    ON helpdesk_tickets (community_id, status);

CREATE INDEX IF NOT EXISTS idx_ticket_parent
    ON helpdesk_tickets (parent_incident_id);

CREATE INDEX IF NOT EXISTS idx_ticket_assignee
    ON helpdesk_tickets (assigned_technician_id);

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

ALTER TABLE escalation_rules
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS category VARCHAR(40),
    ADD COLUMN IF NOT EXISTS escalation_level INTEGER,
    ADD COLUMN IF NOT EXISTS escalate_after_minutes INTEGER,
    ADD COLUMN IF NOT EXISTS escalate_to_role VARCHAR(40),
    ADD COLUMN IF NOT EXISTS pause_during_off_hours BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS off_hours_start INTEGER DEFAULT 22,
    ADD COLUMN IF NOT EXISTS off_hours_end INTEGER DEFAULT 7,
    ADD COLUMN IF NOT EXISTS active BOOLEAN DEFAULT TRUE;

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

ALTER TABLE technicians
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS name VARCHAR(100),
    ADD COLUMN IF NOT EXISTS phone VARCHAR(15),
    ADD COLUMN IF NOT EXISTS primary_skill VARCHAR(40),
    ADD COLUMN IF NOT EXISTS secondary_skills VARCHAR(200),
    ADD COLUMN IF NOT EXISTS current_tower VARCHAR(20),
    ADD COLUMN IF NOT EXISTS shift_start TIME DEFAULT '08:00:00',
    ADD COLUMN IF NOT EXISTS shift_end TIME DEFAULT '18:00:00',
    ADD COLUMN IF NOT EXISTS active_ticket_count INTEGER DEFAULT 0,
    ADD COLUMN IF NOT EXISTS max_concurrent_tickets INTEGER DEFAULT 5,
    ADD COLUMN IF NOT EXISTS is_available BOOLEAN DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS active BOOLEAN DEFAULT TRUE;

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

ALTER TABLE tower_distances
    ADD COLUMN IF NOT EXISTS community_id BIGINT,
    ADD COLUMN IF NOT EXISTS tower_a VARCHAR(20),
    ADD COLUMN IF NOT EXISTS tower_b VARCHAR(20),
    ADD COLUMN IF NOT EXISTS walk_minutes INTEGER;

CREATE INDEX IF NOT EXISTS idx_tower_distances_lookup
    ON tower_distances (community_id, tower_a, tower_b);

-- V614: Persistent Experiences, Bookings, Waitlist, Refunds, Reviews & User Interests

CREATE TABLE IF NOT EXISTS experiences (
    id VARCHAR(64) PRIMARY KEY,
    community_id BIGINT,
    organizer_user_id BIGINT,
    title VARCHAR(200) NOT NULL,
    category VARCHAR(40) NOT NULL,
    emoji VARCHAR(20),
    backdrop_color VARCHAR(20),
    description TEXT,
    organizer_name VARCHAR(120),
    organizer_verified BOOLEAN NOT NULL DEFAULT FALSE,
    venue VARCHAR(200),
    venue_area VARCHAR(120),
    start_date VARCHAR(40),
    start_time VARCHAR(20),
    duration_mins INTEGER,
    is_free BOOLEAN NOT NULL DEFAULT FALSE,
    price_individual INTEGER,
    price_group INTEGER,
    group_min_size INTEGER,
    group_current_size INTEGER,
    group_deadline VARCHAR(40),
    visibility VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    community_tag VARCHAR(80),
    capacity INTEGER NOT NULL DEFAULT 50,
    registered_count INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'UPCOMING',
    is_featured BOOLEAN NOT NULL DEFAULT FALSE,
    tags_csv TEXT,
    age_suitability VARCHAR(80),
    refund_policy VARCHAR(160),
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_experiences_community ON experiences(community_id);
CREATE INDEX IF NOT EXISTS idx_experiences_category ON experiences(category);

CREATE TABLE IF NOT EXISTS experience_bookings (
    booking_id VARCHAR(64) PRIMARY KEY,
    experience_id VARCHAR(64) NOT NULL REFERENCES experiences(id) ON DELETE CASCADE,
    user_id BIGINT,
    community_id BIGINT,
    resident_name VARCHAR(120),
    resident_phone VARCHAR(30),
    ticket_type VARCHAR(30) NOT NULL DEFAULT 'GENERAL',
    attendee_count INTEGER NOT NULL DEFAULT 1,
    total_amount NUMERIC(12, 2) NOT NULL DEFAULT 0,
    original_amount NUMERIC(12, 2) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(12, 2) NOT NULL DEFAULT 0,
    coupon_code VARCHAR(40),
    status VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    booked_at VARCHAR(40),
    qr_data VARCHAR(255),
    refund_status VARCHAR(30) NOT NULL DEFAULT 'NONE',
    checked_in BOOLEAN NOT NULL DEFAULT FALSE,
    checked_in_at VARCHAR(40),
    family_members_json TEXT,
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_exp_bookings_exp ON experience_bookings(experience_id);
CREATE INDEX IF NOT EXISTS idx_exp_bookings_user ON experience_bookings(user_id);

CREATE TABLE IF NOT EXISTS experience_waitlist (
    waitlist_id VARCHAR(64) PRIMARY KEY,
    experience_id VARCHAR(64) NOT NULL REFERENCES experiences(id) ON DELETE CASCADE,
    user_id BIGINT,
    position INTEGER NOT NULL,
    name VARCHAR(120),
    phone VARCHAR(30),
    joined_at VARCHAR(40),
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_exp_waitlist_exp ON experience_waitlist(experience_id, position);

CREATE TABLE IF NOT EXISTS experience_refunds (
    refund_id VARCHAR(64) PRIMARY KEY,
    booking_id VARCHAR(64) NOT NULL,
    user_id BIGINT,
    reason TEXT,
    amount_requested NUMERIC(12, 2) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'REQUESTED',
    requested_at VARCHAR(40),
    estimated_days INTEGER NOT NULL DEFAULT 5,
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_exp_refunds_booking ON experience_refunds(booking_id);

CREATE TABLE IF NOT EXISTS experience_reviews (
    review_id VARCHAR(64) PRIMARY KEY,
    experience_id VARCHAR(64) NOT NULL,
    user_id BIGINT,
    reviewer_name VARCHAR(120),
    reviewer_initials VARCHAR(10),
    rating DOUBLE PRECISION NOT NULL,
    title VARCHAR(200),
    body TEXT,
    attended_date VARCHAR(40),
    created_at VARCHAR(40),
    helpful_count INTEGER NOT NULL DEFAULT 0,
    verified_attendee BOOLEAN NOT NULL DEFAULT TRUE,
    photos_count INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_exp_reviews_exp ON experience_reviews(experience_id);

CREATE TABLE IF NOT EXISTS experience_user_interests (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    interests_csv TEXT,
    updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW()
);

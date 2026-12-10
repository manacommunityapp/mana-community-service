-- V681: Complete inter-community network tables & federation audit hardening

ALTER TABLE community_federation_links
    ADD COLUMN IF NOT EXISTS initiated_by_community_id BIGINT;

-- Cross-community sports tournament federation invitations & approvals
CREATE TABLE IF NOT EXISTS sports_tournament_federation_links (
    id                    BIGSERIAL PRIMARY KEY,
    tournament_id         BIGINT NOT NULL,
    host_community_id     BIGINT NOT NULL,
    partner_community_id  BIGINT NOT NULL,
    federation_link_id    BIGINT,
    status                VARCHAR(30) NOT NULL DEFAULT 'INVITED', -- INVITED, ACCEPTED, DECLINED
    invited_by_user_id    BIGINT NOT NULL,
    responded_by_user_id  BIGINT,
    responded_at          TIMESTAMPTZ,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(tournament_id, partner_community_id)
);

CREATE INDEX IF NOT EXISTS idx_tourney_fed_partner
    ON sports_tournament_federation_links(partner_community_id, status);
CREATE INDEX IF NOT EXISTS idx_tourney_fed_tourney
    ON sports_tournament_federation_links(tournament_id, status);

-- Community Professional & Resident-Alumni Network
CREATE TABLE IF NOT EXISTS cpn_member_profiles (
    id                      BIGSERIAL PRIMARY KEY,
    user_id                 BIGINT NOT NULL UNIQUE,
    community_id            BIGINT NOT NULL,
    alumni_of_community_id  BIGINT,
    is_alumni               BOOLEAN NOT NULL DEFAULT FALSE,
    full_name               VARCHAR(150) NOT NULL,
    flat_label              VARCHAR(60),
    headline                VARCHAR(200),
    company                 VARCHAR(150),
    role_title              VARCHAR(150),
    domain                  VARCHAR(100),
    skills                  TEXT,
    years_experience        INT NOT NULL DEFAULT 0,
    mentorship_available    BOOLEAN NOT NULL DEFAULT FALSE,
    open_to_referrals       BOOLEAN NOT NULL DEFAULT FALSE,
    verified_tenure_months  INT NOT NULL DEFAULT 0,
    reputation_score        NUMERIC(5,2) NOT NULL DEFAULT 50.00,
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_cpn_profile_comm ON cpn_member_profiles(community_id, active);
CREATE INDEX IF NOT EXISTS idx_cpn_profile_alumni ON cpn_member_profiles(alumni_of_community_id, is_alumni);

CREATE TABLE IF NOT EXISTS cpn_job_referrals (
    id                BIGSERIAL PRIMARY KEY,
    community_id      BIGINT NOT NULL,
    posted_by_user_id BIGINT NOT NULL,
    posted_by_name    VARCHAR(150),
    title             VARCHAR(200) NOT NULL,
    company           VARCHAR(150) NOT NULL,
    location          VARCHAR(150),
    job_type          VARCHAR(50) NOT NULL DEFAULT 'FULL_TIME',
    domain            VARCHAR(100),
    description       TEXT,
    apply_url         VARCHAR(500),
    referral_count    INT NOT NULL DEFAULT 0,
    active            BOOLEAN NOT NULL DEFAULT TRUE,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_cpn_jobs_comm ON cpn_job_referrals(community_id, active, created_at DESC);

CREATE TABLE IF NOT EXISTS cpn_mentorship_bookings (
    id                BIGSERIAL PRIMARY KEY,
    mentor_profile_id BIGINT NOT NULL,
    mentor_user_id    BIGINT NOT NULL,
    mentee_user_id    BIGINT NOT NULL,
    community_id      BIGINT NOT NULL,
    topic             VARCHAR(250) NOT NULL,
    preferred_slot    VARCHAR(120),
    notes             TEXT,
    status            VARCHAR(30) NOT NULL DEFAULT 'REQUESTED', -- REQUESTED, ACCEPTED, COMPLETED, DECLINED
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_cpn_mentor_book ON cpn_mentorship_bookings(mentor_user_id, status);
CREATE INDEX IF NOT EXISTS idx_cpn_mentee_book ON cpn_mentorship_bookings(mentee_user_id, created_at DESC);

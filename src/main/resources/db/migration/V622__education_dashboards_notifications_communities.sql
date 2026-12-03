CREATE TABLE IF NOT EXISTS manacommunity.education_notifications (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL,
 recipient_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id), notification_type VARCHAR(40) NOT NULL,
 title VARCHAR(180) NOT NULL, body VARCHAR(1200) NOT NULL, reference_type VARCHAR(40), reference_id BIGINT,
 read_at TIMESTAMPTZ, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_notifications_inbox ON manacommunity.education_notifications(recipient_user_id,created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_parent_groups (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, section_id BIGINT,
 name VARCHAR(160) NOT NULL, description VARCHAR(600), status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','ARCHIVED')),
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id),
 FOREIGN KEY(section_id,institution_id,community_id) REFERENCES manacommunity.education_sections(id,institution_id,community_id), UNIQUE(institution_id,name)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_parent_group_members (
 id BIGSERIAL PRIMARY KEY, group_id BIGINT NOT NULL REFERENCES manacommunity.education_parent_groups(id) ON DELETE CASCADE,
 institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, guardian_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
 status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','REMOVED')), joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 UNIQUE(group_id,guardian_user_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_parent_group_posts (
 id BIGSERIAL PRIMARY KEY, group_id BIGINT NOT NULL REFERENCES manacommunity.education_parent_groups(id) ON DELETE CASCADE,
 author_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id), body VARCHAR(3000) NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), edited_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS manacommunity.education_sports_leagues (
 id BIGSERIAL PRIMARY KEY, name VARCHAR(180) NOT NULL, sport VARCHAR(80) NOT NULL, age_group VARCHAR(40), season VARCHAR(80),
 starts_on DATE, ends_on DATE, venue VARCHAR(180), status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','OPEN','SCHEDULED','COMPLETED','CANCELLED')),
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS manacommunity.education_sports_league_institutions (
 id BIGSERIAL PRIMARY KEY, league_id BIGINT NOT NULL REFERENCES manacommunity.education_sports_leagues(id) ON DELETE CASCADE,
 institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, team_name VARCHAR(120), status VARCHAR(16) NOT NULL DEFAULT 'INVITED' CHECK(status IN ('INVITED','ACCEPTED','WITHDRAWN')),
 joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id), UNIQUE(league_id,institution_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_sports_matches (
 id BIGSERIAL PRIMARY KEY, league_id BIGINT NOT NULL REFERENCES manacommunity.education_sports_leagues(id) ON DELETE CASCADE,
 home_participant_id BIGINT NOT NULL REFERENCES manacommunity.education_sports_league_institutions(id), away_participant_id BIGINT NOT NULL REFERENCES manacommunity.education_sports_league_institutions(id),
 starts_at TIMESTAMPTZ, venue VARCHAR(180), home_score INTEGER, away_score INTEGER, status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED' CHECK(status IN ('SCHEDULED','LIVE','COMPLETED','CANCELLED')),
 CHECK(home_participant_id<>away_participant_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_marketplace_listings (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, seller_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
 category VARCHAR(40) NOT NULL CHECK(category IN ('BOOK','UNIFORM','EQUIPMENT','SERVICE','OTHER')), title VARCHAR(180) NOT NULL, description VARCHAR(1200),
 price NUMERIC(12,2) NOT NULL CHECK(price>=0), currency VARCHAR(8) NOT NULL DEFAULT 'INR', media_id UUID, condition VARCHAR(20), status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','SOLD','INACTIVE')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_marketplace_search ON manacommunity.education_marketplace_listings(category,status,created_at DESC);
CREATE TABLE IF NOT EXISTS manacommunity.education_marketplace_orders (
 id BIGSERIAL PRIMARY KEY, listing_id BIGINT NOT NULL REFERENCES manacommunity.education_marketplace_listings(id), buyer_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
 quantity INTEGER NOT NULL DEFAULT 1 CHECK(quantity>0), unit_price NUMERIC(12,2) NOT NULL, total NUMERIC(12,2) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'PLACED' CHECK(status IN ('PLACED','ACCEPTED','READY','COMPLETED','CANCELLED')),
 payment_reference VARCHAR(120), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

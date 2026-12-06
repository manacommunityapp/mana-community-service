-- Pets: gender, vaccination history and the date the owner was last reminded.
ALTER TABLE manacommunity.pet ADD COLUMN IF NOT EXISTS gender VARCHAR(10);
ALTER TABLE manacommunity.pet ADD COLUMN IF NOT EXISTS last_vaccine_reminder_on DATE;

CREATE TABLE IF NOT EXISTS manacommunity.pet_vaccination (
    id BIGSERIAL PRIMARY KEY,
    pet_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    vaccine_name VARCHAR(100) NOT NULL,
    given_on DATE NOT NULL,
    next_due_on DATE,
    vet_name VARCHAR(120),
    certificate_url VARCHAR(500),
    recorded_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_pet_vaccination_pet ON manacommunity.pet_vaccination (pet_id, given_on);
CREATE INDEX IF NOT EXISTS idx_pet_vaccination_community ON manacommunity.pet_vaccination (community_id);

-- Surveys with several questions of different kinds.
CREATE TABLE IF NOT EXISTS survey (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    anonymous BOOLEAN NOT NULL DEFAULT FALSE,
    tower VARCHAR(50),
    closes_on DATE,
    status VARCHAR(10) NOT NULL,
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_survey_community ON survey (community_id, status);

CREATE TABLE IF NOT EXISTS survey_question (
    id BIGSERIAL PRIMARY KEY,
    survey_id BIGINT NOT NULL REFERENCES survey (id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    prompt VARCHAR(300) NOT NULL,
    type VARCHAR(10) NOT NULL,
    options VARCHAR(2000),
    required BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE INDEX IF NOT EXISTS idx_survey_question_survey ON survey_question (survey_id, position);

CREATE TABLE IF NOT EXISTS survey_answer (
    id BIGSERIAL PRIMARY KEY,
    survey_id BIGINT NOT NULL REFERENCES survey (id) ON DELETE CASCADE,
    question_id BIGINT NOT NULL REFERENCES survey_question (id) ON DELETE CASCADE,
    respondent_id BIGINT,
    answer_text VARCHAR(2000),
    answer_number INTEGER
);
CREATE INDEX IF NOT EXISTS idx_survey_answer_survey ON survey_answer (survey_id, question_id);

CREATE TABLE IF NOT EXISTS survey_participation (
    id BIGSERIAL PRIMARY KEY,
    survey_id BIGINT NOT NULL REFERENCES survey (id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    answered_on DATE NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_survey_participation ON survey_participation (survey_id, user_id);

-- Flats, rooms and PG places residents offer to neighbours.
CREATE TABLE IF NOT EXISTS property_listing (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    owner_name VARCHAR(150),
    flat_label VARCHAR(60),
    kind VARCHAR(10) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    price NUMERIC(14,2) NOT NULL,
    deposit NUMERIC(14,2),
    bedrooms INTEGER,
    bathrooms INTEGER,
    area_sqft INTEGER,
    furnishing VARCHAR(12),
    available_from DATE,
    image_urls VARCHAR(2000),
    status VARCHAR(10) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_property_listing_scope ON property_listing (community_id, status, kind);
CREATE INDEX IF NOT EXISTS idx_property_listing_owner ON property_listing (owner_id);

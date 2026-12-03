CREATE TABLE IF NOT EXISTS manacommunity.education_student_accounts (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, student_id BIGINT NOT NULL,
 user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id), linked_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), linked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id),
 UNIQUE(institution_id,student_id), UNIQUE(institution_id,user_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_alumni_profiles (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, student_id BIGINT NOT NULL UNIQUE,
 alumni_user_id BIGINT REFERENCES manacommunity.app_user(id), graduation_year INTEGER NOT NULL CHECK(graduation_year BETWEEN 1900 AND 2200),
 qualification VARCHAR(160), course_name VARCHAR(180), current_organization VARCHAR(180), current_title VARCHAR(160),
 bio VARCHAR(1200), visibility VARCHAR(16) NOT NULL DEFAULT 'INSTITUTION' CHECK(visibility IN ('PRIVATE','INSTITUTION','NETWORK')),
 available_to_mentor BOOLEAN NOT NULL DEFAULT FALSE, status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','HIDDEN')),
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id),
 UNIQUE(institution_id,student_id)
);
CREATE INDEX IF NOT EXISTS idx_education_alumni_network ON manacommunity.education_alumni_profiles(community_id,institution_id,graduation_year) WHERE status='ACTIVE';
CREATE TABLE IF NOT EXISTS manacommunity.education_alumni_connections (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL,
 requester_alumni_id BIGINT NOT NULL REFERENCES manacommunity.education_alumni_profiles(id), recipient_alumni_id BIGINT NOT NULL REFERENCES manacommunity.education_alumni_profiles(id),
 message VARCHAR(800), status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','ACCEPTED','DECLINED','CANCELLED')),
 created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), reviewed_at TIMESTAMPTZ,
 CHECK(requester_alumni_id<>recipient_alumni_id), UNIQUE(requester_alumni_id,recipient_alumni_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_placement_employers (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, name VARCHAR(180) NOT NULL, website VARCHAR(300), contact_name VARCHAR(160), contact_email VARCHAR(180),
 status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','INACTIVE')), created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id), UNIQUE(institution_id,name)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_placement_jobs (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, employer_id BIGINT NOT NULL REFERENCES manacommunity.education_placement_employers(id),
 title VARCHAR(180) NOT NULL, description TEXT NOT NULL, location VARCHAR(180), employment_type VARCHAR(30) NOT NULL DEFAULT 'FULL_TIME', minimum_qualification VARCHAR(180),
 salary_min NUMERIC(14,2), salary_max NUMERIC(14,2), application_deadline DATE NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','PUBLISHED','CLOSED','CANCELLED')),
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id), CHECK(salary_max IS NULL OR salary_min IS NULL OR salary_max>=salary_min)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_placement_applications (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, job_id BIGINT NOT NULL REFERENCES manacommunity.education_placement_jobs(id),
 student_id BIGINT NOT NULL, cover_note VARCHAR(2000), resume_media_id UUID, status VARCHAR(24) NOT NULL DEFAULT 'APPLIED' CHECK(status IN ('APPLIED','SHORTLISTED','INTERVIEW','OFFERED','ACCEPTED','REJECTED','WITHDRAWN')),
 applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id), UNIQUE(job_id,student_id)
);
CREATE INDEX IF NOT EXISTS idx_education_placement_jobs ON manacommunity.education_placement_jobs(institution_id,community_id,status,application_deadline);
CREATE INDEX IF NOT EXISTS idx_education_placement_apps ON manacommunity.education_placement_applications(student_id,community_id,status);
CREATE TABLE IF NOT EXISTS manacommunity.education_placement_application_history (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, application_id BIGINT NOT NULL REFERENCES manacommunity.education_placement_applications(id),
 previous_status VARCHAR(24), new_status VARCHAR(24) NOT NULL, note VARCHAR(1000), changed_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

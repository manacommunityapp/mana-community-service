-- Education P3 gap (Vikku parity): granular roles via a per-institution permission matrix, several roles per member,
-- campus (branch) scope for members, class teachers, and an audit trail of access changes.
-- The role and permission catalogues live in code (EducationRole / EducationPermission); the database holds each institution's matrix.

CREATE TABLE IF NOT EXISTS manacommunity.education_permission_matrix (
    institution_id BIGINT PRIMARY KEY,
    community_id BIGINT NOT NULL,
    seeded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_matrix_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_role_permissions (
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    role_code VARCHAR(30) NOT NULL,
    permission VARCHAR(40) NOT NULL,
    PRIMARY KEY (institution_id, role_code, permission),
    CONSTRAINT fk_edu_role_perm_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

-- Roles held in addition to the single primary role stored on the member row.
CREATE TABLE IF NOT EXISTS manacommunity.education_member_roles (
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role_code VARCHAR(30) NOT NULL,
    assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (institution_id, user_id, role_code),
    CONSTRAINT fk_edu_member_role_member FOREIGN KEY (institution_id, user_id)
        REFERENCES manacommunity.education_institution_members(institution_id, user_id) ON DELETE CASCADE
);

-- A member with no rows here works at every campus; with rows, only at those.
CREATE TABLE IF NOT EXISTS manacommunity.education_member_branches (
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    PRIMARY KEY (institution_id, user_id, branch_id),
    CONSTRAINT fk_edu_member_branch_member FOREIGN KEY (institution_id, user_id)
        REFERENCES manacommunity.education_institution_members(institution_id, user_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_member_branch_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id) ON DELETE CASCADE
);

ALTER TABLE manacommunity.education_sections
    ADD COLUMN IF NOT EXISTS class_teacher_user_id BIGINT REFERENCES manacommunity.app_user(id);
CREATE INDEX IF NOT EXISTS idx_edu_section_class_teacher ON manacommunity.education_sections (institution_id, community_id, class_teacher_user_id)
    WHERE class_teacher_user_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_role_audit (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    target_user_id BIGINT,
    action VARCHAR(24) NOT NULL CHECK (action IN ('ROLES_CHANGED','MATRIX_CHANGED','MATRIX_RESET','CAMPUS_SCOPE_CHANGED','CLASS_TEACHER_CHANGED')),
    detail JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_role_audit_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_role_audit_inst ON manacommunity.education_role_audit (institution_id, community_id, created_at DESC);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_permission_matrix', 'education_role_permissions', 'education_member_roles', 'education_member_branches', 'education_role_audit'] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I '
            || 'USING (community_id = manacommunity.current_tenant_community_id()) '
            || 'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl);
    END LOOP;
END $$;

-- V795: Institution-independent parent/guardian message reply & read-receipt helpers
-- Keeps FORCE ROW LEVEL SECURITY and tenant_community_isolation_policy intact on
-- education_parent_messages, education_student_guardians, and education_institution_members
-- while enabling standalone non-resident parents (user.community_id IS NULL) to reply
-- strictly to ACTIVE school staff of their ACTIVE, portal_access-enabled children.

CREATE OR REPLACE FUNCTION manacommunity.education_parent_send_reply(
    p_guardian_user_id BIGINT,
    p_student_id BIGINT,
    p_staff_user_id BIGINT,
    p_subject VARCHAR,
    p_body TEXT
)
RETURNS TABLE (
    id BIGINT,
    student_id BIGINT,
    recipient_user_id BIGINT,
    sender_user_id BIGINT,
    subject VARCHAR,
    message_type VARCHAR,
    sent_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
DECLARE
    v_institution_id BIGINT;
    v_community_id   BIGINT;
    v_staff_ok       BOOLEAN;
    v_msg_id         BIGINT;
BEGIN
    SELECT s.institution_id, s.community_id
      INTO v_institution_id, v_community_id
    FROM manacommunity.education_student_guardians g
    JOIN manacommunity.education_students s
      ON s.id = g.student_id
     AND s.institution_id = g.institution_id
     AND s.community_id = g.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND g.student_id = p_student_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    LIMIT 1;

    IF v_institution_id IS NULL THEN
        RAISE EXCEPTION 'An active guardian relationship is required to contact the school'
            USING ERRCODE = '42501';
    END IF;

    SELECT EXISTS (
        SELECT 1
        FROM manacommunity.education_institution_members m
        WHERE m.institution_id = v_institution_id
          AND m.community_id = v_community_id
          AND m.user_id = p_staff_user_id
          AND m.status = 'ACTIVE'
          AND m.role IN ('OWNER', 'ADMIN', 'PRINCIPAL', 'TEACHER')
    ) INTO v_staff_ok;

    IF NOT v_staff_ok THEN
        RAISE EXCEPTION 'staffUserId must be an active school administrator or teacher'
            USING ERRCODE = '22023';
    END IF;

    INSERT INTO manacommunity.education_parent_messages(
        institution_id, community_id, student_id,
        recipient_user_id, sender_user_id, subject, body, message_type
    )
    VALUES (
        v_institution_id, v_community_id, p_student_id,
        p_staff_user_id, p_guardian_user_id, p_subject, p_body, 'PARENT_REPLY'
    )
    RETURNING manacommunity.education_parent_messages.id INTO v_msg_id;

    RETURN QUERY
    SELECT msg.id, msg.student_id, msg.recipient_user_id, msg.sender_user_id,
           msg.subject, msg.message_type, msg.sent_at
    FROM manacommunity.education_parent_messages msg
    WHERE msg.id = v_msg_id;
END;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_parent_mark_message_read(
    p_guardian_user_id BIGINT,
    p_message_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    read_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
BEGIN
    RETURN QUERY
    UPDATE manacommunity.education_parent_messages msg
    SET read_at = COALESCE(msg.read_at, NOW())
    WHERE msg.id = p_message_id
      AND msg.recipient_user_id = p_guardian_user_id
      AND EXISTS (
          SELECT 1
          FROM manacommunity.education_student_guardians g
          WHERE g.student_id = msg.student_id
            AND g.community_id = msg.community_id
            AND g.guardian_user_id = p_guardian_user_id
            AND g.status = 'ACTIVE'
            AND g.portal_access = TRUE
      )
    RETURNING msg.id, msg.read_at;
END;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_parent_send_reply(BIGINT, BIGINT, BIGINT, VARCHAR, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION manacommunity.education_parent_mark_message_read(BIGINT, BIGINT) FROM PUBLIC;

DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_send_reply(BIGINT, BIGINT, BIGINT, VARCHAR, TEXT) TO %I', current_user);
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_mark_message_read(BIGINT, BIGINT) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_send_reply(BIGINT, BIGINT, BIGINT, VARCHAR, TEXT) TO %I', role_name);
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_mark_message_read(BIGINT, BIGINT) TO %I', role_name);
        END IF;
    END LOOP;
END $$;

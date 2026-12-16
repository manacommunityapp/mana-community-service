-- V701: Idempotent backfill from legacy chat tables (chat_conversation / chat_participant / chat_message)
-- into unified comm_* tables, preserving legacy_id for zero-downtime API backward compatibility.

DO $$
DECLARE
    v_conv RECORD;
    v_uuid UUID;
    v_max_seq BIGINT;
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'manacommunity' AND table_name = 'chat_conversation') THEN
        FOR v_conv IN SELECT * FROM manacommunity.chat_conversation LOOP
            IF NOT EXISTS (SELECT 1 FROM manacommunity.comm_conversation WHERE legacy_id = v_conv.id) THEN
                v_uuid := md5('comm_conv:' || v_conv.id::text)::uuid;

                INSERT INTO manacommunity.comm_conversation (
                    id, legacy_id, community_id, scope, type, title,
                    last_message_preview, last_message_at, is_active, created_at, updated_at
                ) VALUES (
                    v_uuid,
                    v_conv.id,
                    v_conv.community_id,
                    'SINGLE_COMMUNITY',
                    COALESCE(v_conv.type, 'DIRECT'),
                    COALESCE(v_conv.title, v_conv.name),
                    v_conv.last_message,
                    v_conv.last_message_at,
                    COALESCE(v_conv.is_active, TRUE),
                    COALESCE(v_conv.created_at, CURRENT_TIMESTAMP),
                    COALESCE(v_conv.updated_at, CURRENT_TIMESTAMP)
                )
                ON CONFLICT (legacy_id) DO NOTHING;

                INSERT INTO manacommunity.comm_conversation_sequence (conversation_id, next_seq, updated_at)
                VALUES (v_uuid, 0, CURRENT_TIMESTAMP)
                ON CONFLICT (conversation_id) DO NOTHING;
            END IF;
        END LOOP;
    END IF;

    -- Backfill participants from chat_participant
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'manacommunity' AND table_name = 'chat_participant') THEN
        INSERT INTO manacommunity.comm_conversation_member (
            id, conversation_id, user_id, role, is_active, joined_at
        )
        SELECT
            md5('comm_member:' || p.conversation_id::text || ':' || p.user_id::text)::uuid,
            c.id,
            p.user_id,
            'MEMBER',
            TRUE,
            COALESCE(p.created_at, CURRENT_TIMESTAMP)
        FROM manacommunity.chat_participant p
        JOIN manacommunity.comm_conversation c ON c.legacy_id = p.conversation_id
        JOIN manacommunity.app_user u ON u.id = p.user_id
        ON CONFLICT (conversation_id, user_id) DO NOTHING;
    END IF;

    -- Backfill messages from chat_message
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = 'manacommunity' AND table_name = 'chat_message') THEN
        INSERT INTO manacommunity.comm_message (
            id, created_at, conversation_id, seq_no, sender_id, message_type, content, is_edited, is_deleted, edited_at
        )
        SELECT
            md5('comm_msg:' || m.id::text)::uuid,
            COALESCE(m.created_at, m.timestamp, CURRENT_TIMESTAMP),
            c.id,
            ROW_NUMBER() OVER (PARTITION BY c.id ORDER BY COALESCE(m.created_at, m.timestamp, CURRENT_TIMESTAMP), m.id),
            COALESCE(m.sender_id, 0),
            COALESCE(m.message_type, m.type, 'TEXT'),
            m.content,
            COALESCE(m.is_edited, FALSE),
            COALESCE(m.is_deleted, FALSE),
            m.edited_at
        FROM manacommunity.chat_message m
        JOIN manacommunity.comm_conversation c ON c.legacy_id = m.conversation_id
        WHERE NOT EXISTS (
            SELECT 1 FROM manacommunity.comm_message existing
            WHERE existing.id = md5('comm_msg:' || m.id::text)::uuid
        );

        -- Sync sequence counters & last_message_seq
        FOR v_conv IN
            SELECT c.id AS cid, COALESCE(MAX(m.seq_no), 0) AS max_seq
            FROM manacommunity.comm_conversation c
            LEFT JOIN manacommunity.comm_message m ON m.conversation_id = c.id
            GROUP BY c.id
        LOOP
            UPDATE manacommunity.comm_conversation_sequence
               SET next_seq = GREATEST(next_seq, v_conv.max_seq),
                   updated_at = CURRENT_TIMESTAMP
             WHERE conversation_id = v_conv.cid;

            UPDATE manacommunity.comm_conversation
               SET last_message_seq = GREATEST(last_message_seq, v_conv.max_seq)
             WHERE id = v_conv.cid;
        END LOOP;
    END IF;
END $$;

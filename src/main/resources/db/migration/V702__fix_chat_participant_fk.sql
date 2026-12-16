-- V702: Repoint chat_participant.conversation_id FK from chat_conversation(id)
-- to legacy_chat_conversation(id), matching ConversationParticipant -> LegacyConversation.

DO $$
DECLARE
    existing_fk text;
    col_attnum  smallint;
BEGIN
    IF to_regclass('manacommunity.chat_participant') IS NOT NULL
       AND to_regclass('manacommunity.legacy_chat_conversation') IS NOT NULL THEN

        SELECT a.attnum INTO col_attnum
        FROM pg_attribute a
        JOIN pg_class rel ON rel.oid = a.attrelid
        JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
        WHERE nsp.nspname = 'manacommunity'
          AND rel.relname = 'chat_participant'
          AND a.attname = 'conversation_id';

        FOR existing_fk IN
            SELECT con.conname
            FROM pg_constraint con
            JOIN pg_class rel ON rel.oid = con.conrelid
            JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
            WHERE nsp.nspname = 'manacommunity'
              AND rel.relname = 'chat_participant'
              AND con.contype = 'f'
              AND con.conkey = ARRAY[col_attnum]
        LOOP
            EXECUTE format('ALTER TABLE manacommunity.chat_participant DROP CONSTRAINT %I', existing_fk);
        END LOOP;

        ALTER TABLE manacommunity.chat_participant
            ADD CONSTRAINT fk_chat_participant_conversation
            FOREIGN KEY (conversation_id)
            REFERENCES manacommunity.legacy_chat_conversation(id)
            ON DELETE CASCADE
            NOT VALID;

        BEGIN
            ALTER TABLE manacommunity.chat_participant
                VALIDATE CONSTRAINT fk_chat_participant_conversation;
        EXCEPTION WHEN OTHERS THEN
            RAISE NOTICE 'Could not validate existing chat_participant rows against legacy_chat_conversation: %', SQLERRM;
        END;
    END IF;
END $$;

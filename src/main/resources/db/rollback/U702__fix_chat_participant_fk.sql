-- U702: Rollback for V702__fix_chat_participant_fk.sql

DO $$
BEGIN
    IF to_regclass('manacommunity.chat_participant') IS NOT NULL THEN
        ALTER TABLE manacommunity.chat_participant
            DROP CONSTRAINT IF EXISTS fk_chat_participant_conversation;
    END IF;
END $$;

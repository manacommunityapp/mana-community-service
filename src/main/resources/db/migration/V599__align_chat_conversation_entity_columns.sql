-- Older installations may have chat_conversation created by SchemaConstraintPatcher,
-- whose legacy shape uses title and omits fields now mapped by Conversation.
ALTER TABLE manacommunity.chat_conversation
    ADD COLUMN IF NOT EXISTS name VARCHAR(200);

ALTER TABLE manacommunity.chat_conversation
    ADD COLUMN IF NOT EXISTS linked_entity_id BIGINT;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'chat_conversation'
          AND column_name = 'title'
    ) THEN
        UPDATE manacommunity.chat_conversation
           SET name = title
         WHERE name IS NULL;
    END IF;
END $$;

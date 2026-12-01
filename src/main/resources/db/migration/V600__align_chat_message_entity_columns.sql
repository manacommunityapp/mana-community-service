-- Older installations may have chat_message created by SchemaConstraintPatcher,
-- whose legacy shape uses type/created_at and omits newer mapped fields.
ALTER TABLE manacommunity.chat_message
    ADD COLUMN IF NOT EXISTS message_type VARCHAR(20);

ALTER TABLE manacommunity.chat_message
    ADD COLUMN IF NOT EXISTS attachments_json TEXT;

ALTER TABLE manacommunity.chat_message
    ADD COLUMN IF NOT EXISTS reply_to_message_id BIGINT;

ALTER TABLE manacommunity.chat_message
    ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'chat_message'
          AND column_name = 'type'
    ) THEN
        EXECUTE 'UPDATE manacommunity.chat_message SET message_type = COALESCE(message_type, type, ''TEXT'') WHERE message_type IS NULL';
    ELSE
        UPDATE manacommunity.chat_message
           SET message_type = 'TEXT'
         WHERE message_type IS NULL;
    END IF;

    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'chat_message'
          AND column_name = 'created_at'
    ) THEN
        UPDATE manacommunity.chat_message
           SET timestamp = created_at;
    END IF;
END $$;

ALTER TABLE manacommunity.chat_message
    ALTER COLUMN message_type SET DEFAULT 'TEXT';

ALTER TABLE manacommunity.chat_message
    ALTER COLUMN message_type SET NOT NULL;

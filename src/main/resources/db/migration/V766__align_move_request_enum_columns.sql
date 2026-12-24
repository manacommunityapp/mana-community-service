-- Align the enum columns of the move request tables with JPA @Enumerated(EnumType.STRING), as V517 did for
-- delivery_slot and payment_order, so that saving and filtering work on PostgreSQL.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity' AND table_name = 'move_request'
          AND column_name = 'move_type' AND data_type = 'USER-DEFINED'
    ) THEN
        ALTER TABLE manacommunity.move_request ALTER COLUMN move_type TYPE VARCHAR(20) USING move_type::text;
    END IF;

    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity' AND table_name = 'move_request'
          AND column_name = 'status' AND data_type = 'USER-DEFINED'
    ) THEN
        ALTER TABLE manacommunity.move_request ALTER COLUMN status DROP DEFAULT;
        ALTER TABLE manacommunity.move_request ALTER COLUMN status TYPE VARCHAR(20) USING status::text;
        ALTER TABLE manacommunity.move_request ALTER COLUMN status SET DEFAULT 'REQUESTED';
    END IF;

    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity' AND table_name = 'move_checklist_item'
          AND column_name = 'move_type' AND data_type = 'USER-DEFINED'
    ) THEN
        ALTER TABLE manacommunity.move_checklist_item ALTER COLUMN move_type TYPE VARCHAR(20) USING move_type::text;
    END IF;
END $$;

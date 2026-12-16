-- V703: Ensure family_members.avatar is TEXT (prevents SQLSTATE 22001 VALUE_TOO_LONG if V82_1 was skipped)
DO $$
BEGIN
  IF to_regclass('manacommunity.family_members') IS NOT NULL THEN
    IF EXISTS (
      SELECT 1 FROM information_schema.columns
      WHERE table_schema = 'manacommunity'
        AND table_name = 'family_members'
        AND column_name = 'avatar'
        AND data_type = 'character varying'
    ) THEN
      ALTER TABLE manacommunity.family_members
        ALTER COLUMN avatar TYPE TEXT;
    END IF;
  END IF;
END $$;

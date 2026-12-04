-- AttendancePunch.punchTime is LocalTime; generated DDL incorrectly used VARCHAR.
-- Guard: skip if the column is already a TIME type (prod may have been created correctly).
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name   = 'staff_attendance_punches'
          AND column_name  = 'punch_time'
          AND data_type    = 'character varying'
    ) THEN
        EXECUTE $ddl$
            ALTER TABLE manacommunity.staff_attendance_punches
                ALTER COLUMN punch_time TYPE TIME(6) WITHOUT TIME ZONE
                USING NULLIF(btrim(punch_time), '')::TIME(6) WITHOUT TIME ZONE
        $ddl$;
    END IF;
END $$;

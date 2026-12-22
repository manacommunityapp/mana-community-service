-- ParcelLog uses EnumType.STRING. PostgreSQL's native enum cannot compare with
-- JDBC VARCHAR parameters, so use the same representation as the entity while
-- retaining the original allowed values and existing records.
DO $$
BEGIN
  IF to_regclass('manacommunity.parcel_log') IS NOT NULL THEN
    ALTER TABLE manacommunity.parcel_log ALTER COLUMN status DROP DEFAULT;
    ALTER TABLE manacommunity.parcel_log
      ALTER COLUMN status TYPE VARCHAR(20) USING status::text;
    ALTER TABLE manacommunity.parcel_log ALTER COLUMN status SET DEFAULT 'RECEIVED';
    ALTER TABLE manacommunity.parcel_log DROP CONSTRAINT IF EXISTS ck_parcel_log_status;
    ALTER TABLE manacommunity.parcel_log ADD CONSTRAINT ck_parcel_log_status
      CHECK (status IN ('RECEIVED', 'NOTIFIED', 'PICKED_UP', 'RETURNED', 'LOST'));
  END IF;
END $$;

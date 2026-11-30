-- Hibernate maps avgDeviceTempC/peakDeviceTempC without an underscore before
-- the trailing unit letter. Earlier generated DDL included that extra underscore.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'scan_sessions'
           AND column_name = 'avg_device_tempc'
    ) AND EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'scan_sessions'
           AND column_name = 'avg_device_temp_c'
    ) THEN
        ALTER TABLE manacommunity.scan_sessions
            RENAME COLUMN avg_device_temp_c TO avg_device_tempc;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'scan_sessions'
           AND column_name = 'peak_device_tempc'
    ) AND EXISTS (
        SELECT 1 FROM information_schema.columns
         WHERE table_schema = 'manacommunity'
           AND table_name = 'scan_sessions'
           AND column_name = 'peak_device_temp_c'
    ) THEN
        ALTER TABLE manacommunity.scan_sessions
            RENAME COLUMN peak_device_temp_c TO peak_device_tempc;
    END IF;
END $$;

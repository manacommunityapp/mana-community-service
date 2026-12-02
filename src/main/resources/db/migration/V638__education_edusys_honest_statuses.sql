-- V638: Honest EduSys connection/sync statuses (never represent SIMULATED runs as CONNECTED or SYNCED/SUCCESS)

DO $$
DECLARE
    c RECORD;
BEGIN
    FOR c IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'manacommunity.education_edusys_connectors'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%status%'
    LOOP
        EXECUTE format('ALTER TABLE manacommunity.education_edusys_connectors DROP CONSTRAINT %I', c.conname);
    END LOOP;

    FOR c IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'manacommunity.education_edusys_sync_runs'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%status%'
    LOOP
        EXECUTE format('ALTER TABLE manacommunity.education_edusys_sync_runs DROP CONSTRAINT %I', c.conname);
    END LOOP;
END $$;

ALTER TABLE manacommunity.education_edusys_connectors
    ADD CONSTRAINT chk_edu_edusys_connector_status
    CHECK (status IN ('CONFIGURED', 'SIMULATED', 'CONNECTED', 'SYNCED', 'FAILED', 'ERROR', 'PAUSED'));

ALTER TABLE manacommunity.education_edusys_sync_runs
    ADD CONSTRAINT chk_edu_edusys_sync_run_status
    CHECK (status IN ('SIMULATED', 'DRY_RUN_READY', 'SYNCED', 'SUCCESS', 'PARTIAL', 'FAILED'));

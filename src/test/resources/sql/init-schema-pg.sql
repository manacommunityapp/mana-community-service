-- PostgreSQL schema & domain bootstrap for Testcontainers integration tests
-- where Flyway is disabled and Hibernate generates tables with ddl-auto=update.
CREATE SCHEMA IF NOT EXISTS manacommunity;;
CREATE SCHEMA IF NOT EXISTS adtech;;
CREATE SCHEMA IF NOT EXISTS accounting;;
CREATE SCHEMA IF NOT EXISTS clubhouse;;
CREATE SCHEMA IF NOT EXISTS finops;;
CREATE SCHEMA IF NOT EXISTS forensics;;
CREATE SCHEMA IF NOT EXISTS localization;;
CREATE SCHEMA IF NOT EXISTS recovery;;

DO $$
DECLARE
    t TEXT;
    types TEXT[] := ARRAY[
        'audit_category',
        'basket_frequency',
        'basket_status',
        'cold_chain_type',
        'doc_access_level',
        'doc_scan_status',
        'document_category',
        'document_status',
        'hs_booking_status',
        'hs_booking_type',
        'hs_photo_stage',
        'hs_plan_frequency',
        'hs_plan_status',
        'hs_rework_status',
        'hs_service_category',
        'hs_warranty_status',
        'refund_status',
        'refund_trigger'
    ];
BEGIN
    FOREACH t IN ARRAY types LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_type WHERE typname = t) THEN
            EXECUTE format('CREATE DOMAIN %I AS VARCHAR(64)', t);
        END IF;
    END LOOP;
END $$;;

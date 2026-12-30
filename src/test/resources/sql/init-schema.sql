-- Creates the schemas in H2 before Hibernate DDL runs.
-- Hibernate's default_schema=manacommunity relies on this schema existing.
CREATE SCHEMA IF NOT EXISTS manacommunity;
CREATE SCHEMA IF NOT EXISTS adtech;

-- H2 has no native enum type, so entities whose @Column(columnDefinition = "...")
-- names a real Postgres enum type (created via a Flyway CREATE TYPE ... AS ENUM)
-- fail Hibernate's own DDL generation here with "Unknown data type" -- Flyway is
-- disabled in the test profile (see application-test.yaml), so that CREATE TYPE
-- never runs. CREATE DOMAIN gives H2 a type name it recognizes as plain VARCHAR,
-- matching Postgres's column at runtime since Hibernate binds the enum as a String.
CREATE DOMAIN IF NOT EXISTS basket_frequency AS VARCHAR(20);
CREATE DOMAIN IF NOT EXISTS basket_status AS VARCHAR(20);
CREATE DOMAIN IF NOT EXISTS hs_service_category AS VARCHAR(40);
CREATE DOMAIN IF NOT EXISTS hs_booking_type AS VARCHAR(40);
CREATE DOMAIN IF NOT EXISTS hs_booking_status AS VARCHAR(40);

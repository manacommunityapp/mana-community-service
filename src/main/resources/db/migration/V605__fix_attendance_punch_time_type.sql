-- AttendancePunch.punchTime is LocalTime; generated DDL incorrectly used VARCHAR.
-- PostgreSQL casts standard LocalTime strings (for example, 07:30 or 07:30:00)
-- to TIME while preserving their represented wall-clock time.
ALTER TABLE manacommunity.staff_attendance_punches
    ALTER COLUMN punch_time TYPE TIME(6) WITHOUT TIME ZONE
    USING NULLIF(btrim(punch_time), '')::TIME(6) WITHOUT TIME ZONE;

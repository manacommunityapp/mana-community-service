-- ShiftDefinition.durationHours is a Java double; align the database type with Hibernate.
ALTER TABLE manacommunity.staff_shift_definition
    ALTER COLUMN duration_hours TYPE DOUBLE PRECISION
    USING duration_hours::DOUBLE PRECISION;

-- Arrival estimate on an incident, and the running notes responders add to it.
ALTER TABLE sos_incident ADD COLUMN IF NOT EXISTS eta_minutes INTEGER;

CREATE TABLE IF NOT EXISTS sos_incident_note (
    id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL,
    author_name VARCHAR(150),
    note VARCHAR(1000) NOT NULL,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sos_incident_note_incident ON sos_incident_note (incident_id);

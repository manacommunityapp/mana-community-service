-- A live stream now belongs to either a tournament match or a community event.
ALTER TABLE manacommunity.sports_match_stream ALTER COLUMN match_id DROP NOT NULL;
ALTER TABLE manacommunity.sports_match_stream
    ADD COLUMN IF NOT EXISTS event_id BIGINT REFERENCES manacommunity.event_community(id) ON DELETE CASCADE;
CREATE UNIQUE INDEX IF NOT EXISTS idx_sports_stream_event ON manacommunity.sports_match_stream(event_id);
ALTER TABLE manacommunity.sports_match_stream
    ADD CONSTRAINT chk_sports_stream_owner CHECK (num_nonnulls(match_id, event_id) = 1);

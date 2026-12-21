-- Phase 5: pins keep the approved tool definition (so drift can be diffed field by field);
-- drift events record which finding they belong to.
ALTER TABLE tool_pins ADD COLUMN definition jsonb;

ALTER TABLE drift_events
    ADD COLUMN check_id text,
    ADD COLUMN severity text;

CREATE INDEX idx_drift_events_server_detected ON drift_events (server_key, detected_at DESC);
CREATE INDEX idx_tool_pins_server ON tool_pins (server_key);

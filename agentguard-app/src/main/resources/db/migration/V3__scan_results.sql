-- Phase 6: async scans keep their options, creation time and the full result (for reports).
ALTER TABLE scans
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN options    jsonb,
    ADD COLUMN result     jsonb;

ALTER TABLE flows ADD COLUMN rank integer NOT NULL DEFAULT 0;

CREATE INDEX idx_scans_created ON scans (created_at DESC);
CREATE INDEX idx_findings_scan_severity ON findings (scan_id, severity);

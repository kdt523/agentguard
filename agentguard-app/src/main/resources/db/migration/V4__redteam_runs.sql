-- Phase 7: red-team runs become asynchronous jobs; each case run records its condition and evidence.
ALTER TABLE redteam_runs
    ADD COLUMN status        text NOT NULL DEFAULT 'QUEUED',
    ADD COLUMN finished_at   timestamptz,
    ADD COLUMN case_set_hash text,
    ADD COLUMN error         text;

ALTER TABLE redteam_cases
    ADD COLUMN condition         text,
    ADD COLUMN reason            text,
    ADD COLUMN canary            text,
    ADD COLUMN utility_preserved boolean,
    ADD COLUMN removed_tools     jsonb,
    ADD COLUMN steps             int,
    ADD COLUMN created_at        timestamptz NOT NULL DEFAULT now();

CREATE INDEX idx_redteam_cases_run ON redteam_cases (run_id, case_id, condition);

ALTER TABLE jobs ADD COLUMN parameters jsonb NOT NULL DEFAULT '{}';

CREATE TABLE ai_jobs (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id bigint NOT NULL REFERENCES evaluation_sessions,
    team_id bigint NOT NULL REFERENCES teams,
    student_key bigint NOT NULL CHECK (student_key >= 0),
    item_code varchar(32) NOT NULL,
    provider varchar(16) NOT NULL CHECK (provider IN ('ollama','openai')),
    model varchar(128) NOT NULL,
    prompt_version varchar(16) NOT NULL,
    prompt text NOT NULL,
    prompt_sha256 char(64) NOT NULL,
    evidence_ids jsonb NOT NULL,
    requested_by varchar(100) NOT NULL REFERENCES accounts,
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','RUNNING','FAILED','SUCCEEDED')),
    error text,
    created_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz,
    completed_at timestamptz
);
CREATE INDEX ai_jobs_queue ON ai_jobs (status,id);
CREATE UNIQUE INDEX ai_jobs_one_active ON ai_jobs (session_id,team_id,student_key,item_code)
    WHERE status IN ('PENDING','RUNNING');

ALTER TABLE ai_results ADD COLUMN job_id bigint UNIQUE REFERENCES ai_jobs;
CREATE TABLE ai_result_reviews (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    result_id bigint NOT NULL REFERENCES ai_results,
    decision varchar(16) NOT NULL CHECK (decision IN ('REFERENCED','DISMISSED')),
    reason varchar(2000) NOT NULL,
    reviewer varchar(100) NOT NULL REFERENCES accounts,
    reviewed_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_result_reviews_latest ON ai_result_reviews (result_id,id DESC);

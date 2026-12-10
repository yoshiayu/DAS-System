CREATE TABLE evaluation_notes (
    session_id bigint NOT NULL REFERENCES evaluation_sessions,
    team_id bigint NOT NULL REFERENCES teams,
    student_key bigint NOT NULL CHECK (student_key >= 0),
    strengths varchar(2000) NOT NULL,
    improvements varchar(2000) NOT NULL,
    learning_plan varchar(2000) NOT NULL,
    instructor_summary varchar(4000) NOT NULL,
    updated_by varchar(100) NOT NULL REFERENCES accounts,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(session_id,team_id,student_key)
);

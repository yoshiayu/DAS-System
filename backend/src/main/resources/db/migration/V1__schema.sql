CREATE TABLE accounts (
    username varchar(100) PRIMARY KEY,
    password_hash varchar(100) NOT NULL,
    authority varchar(16) NOT NULL CHECK (authority IN ('ADMIN','INSTRUCTOR','VIEWER'))
);
CREATE TABLE classes (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    academic_year integer NOT NULL CHECK (academic_year BETWEEN 2000 AND 2100),
    semester varchar(16) NOT NULL,
    name varchar(100) NOT NULL,
    UNIQUE (academic_year, semester, name)
);
CREATE TABLE account_classes (
    username varchar(100) REFERENCES accounts,
    class_id bigint REFERENCES classes,
    PRIMARY KEY (username, class_id)
);
CREATE TABLE students (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    class_id bigint NOT NULL REFERENCES classes,
    student_number varchar(40) NOT NULL,
    name varchar(120) NOT NULL,
    github_login varchar(39),
    active boolean NOT NULL DEFAULT true,
    UNIQUE (class_id, student_number),
    UNIQUE (class_id, id)
);
CREATE UNIQUE INDEX student_github_login ON students (class_id, lower(github_login)) WHERE github_login IS NOT NULL;
CREATE TABLE teams (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    class_id bigint NOT NULL REFERENCES classes,
    name varchar(120) NOT NULL,
    project_name varchar(160) NOT NULL,
    format integer NOT NULL CHECK (format IN (1,4,5)),
    baseline_ref varchar(100),
    UNIQUE (class_id, name),
    UNIQUE (id, class_id)
);
CREATE TABLE team_members (
    team_id bigint NOT NULL,
    class_id bigint NOT NULL,
    student_id bigint NOT NULL UNIQUE,
    PRIMARY KEY (team_id, student_id),
    FOREIGN KEY (team_id, class_id) REFERENCES teams (id, class_id),
    FOREIGN KEY (class_id, student_id) REFERENCES students (class_id, id)
);
CREATE TABLE role_master (
    code varchar(8) PRIMARY KEY,
    name text NOT NULL,
    responsibility text NOT NULL
);
CREATE TABLE role_assignments (
    team_id bigint NOT NULL,
    student_id bigint NOT NULL,
    role_code varchar(8) REFERENCES role_master,
    PRIMARY KEY (team_id, role_code),
    FOREIGN KEY (team_id, student_id) REFERENCES team_members
);
CREATE TABLE rubric_versions (
    id varchar(40) PRIMARY KEY,
    academic_year integer NOT NULL,
    semester varchar(16) NOT NULL,
    source_file text NOT NULL,
    source_sha256 char(64) NOT NULL,
    active boolean NOT NULL DEFAULT true
);
CREATE TABLE rubric_items (
    rubric_id varchar(40) REFERENCES rubric_versions,
    code varchar(28) NOT NULL,
    category varchar(16) NOT NULL,
    name text NOT NULL,
    description text NOT NULL,
    points integer NOT NULL CHECK (points > 0),
    position integer NOT NULL CHECK (position > 0),
    source_page integer NOT NULL,
    PRIMARY KEY (rubric_id, code),
    UNIQUE (rubric_id, category, position)
);
CREATE TABLE checklist_items (
    rubric_id varchar(40) REFERENCES rubric_versions,
    code varchar(32) NOT NULL,
    category varchar(24) NOT NULL,
    name text NOT NULL,
    description text NOT NULL,
    due_date date NOT NULL,
    position integer NOT NULL,
    source_page integer NOT NULL,
    PRIMARY KEY (rubric_id, code),
    UNIQUE (rubric_id, category, position)
);
CREATE TABLE evaluation_sessions (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    class_id bigint NOT NULL REFERENCES classes UNIQUE,
    rubric_id varchar(40) NOT NULL REFERENCES rubric_versions,
    phase varchar(16) NOT NULL DEFAULT 'DEVELOPMENT' CHECK (phase IN ('DEVELOPMENT','FINAL')),
    UNIQUE (id, class_id)
);
CREATE TABLE team_assessments (
    session_id bigint NOT NULL,
    team_id bigint NOT NULL,
    class_id bigint NOT NULL,
    revision integer NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT now(),
    finalized_at timestamptz,
    finalized_by varchar(100) REFERENCES accounts,
    snapshot jsonb,
    PRIMARY KEY (session_id, team_id),
    FOREIGN KEY (session_id, class_id) REFERENCES evaluation_sessions (id, class_id),
    FOREIGN KEY (team_id, class_id) REFERENCES teams (id, class_id),
    CHECK ((finalized_at IS NULL) = (snapshot IS NULL))
);
CREATE TABLE evidence (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    team_id bigint NOT NULL REFERENCES teams,
    title varchar(200) NOT NULL,
    source_url varchar(2000),
    notes text NOT NULL,
    created_by varchar(100) NOT NULL REFERENCES accounts,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (team_id, id)
);
CREATE TABLE assessment_items (
    session_id bigint NOT NULL,
    team_id bigint NOT NULL,
    rubric_id varchar(40) NOT NULL,
    student_key bigint NOT NULL CHECK (student_key >= 0),
    item_code varchar(28) NOT NULL,
    grade varchar(16) NOT NULL CHECK (grade IN ('S','A','B','C','D','NOT_DONE')),
    evidence_id bigint NOT NULL,
    comment text NOT NULL,
    substitute_activity text,
    updated_by varchar(100) NOT NULL REFERENCES accounts,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (session_id, team_id, student_key, item_code),
    FOREIGN KEY (session_id, team_id) REFERENCES team_assessments,
    FOREIGN KEY (rubric_id, item_code) REFERENCES rubric_items,
    FOREIGN KEY (team_id, evidence_id) REFERENCES evidence (team_id, id)
);
CREATE TABLE deliverables (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    team_id bigint NOT NULL REFERENCES teams,
    category varchar(24) NOT NULL,
    title varchar(200) NOT NULL,
    source_url varchar(2000),
    submitted_at timestamptz,
    file_name varchar(255),
    file_content bytea,
    UNIQUE (team_id, category),
    CHECK (source_url IS NOT NULL OR file_content IS NOT NULL)
);
CREATE TABLE deliverable_checks (
    team_id bigint NOT NULL REFERENCES teams,
    rubric_id varchar(40) NOT NULL,
    item_code varchar(32) NOT NULL,
    status varchar(24) NOT NULL CHECK (status IN ('UNREVIEWED','SUBMITTED','INSUFFICIENT','VERIFIED','ACCESS_DENIED','NOT_SUBMITTED')),
    note text NOT NULL,
    PRIMARY KEY (team_id, rubric_id, item_code),
    FOREIGN KEY (rubric_id, item_code) REFERENCES checklist_items
);
CREATE TABLE repositories (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    team_id bigint NOT NULL REFERENCES teams,
    owner varchar(100) NOT NULL,
    repo varchar(100) NOT NULL,
    ref varchar(100) NOT NULL,
    UNIQUE (team_id, owner, repo, ref)
);
CREATE TABLE jobs (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    repository_id bigint NOT NULL REFERENCES repositories,
    kind varchar(16) NOT NULL CHECK (kind IN ('GITHUB','SOURCE')),
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED')),
    created_at timestamptz NOT NULL DEFAULT now(),
    started_at timestamptz,
    completed_at timestamptz,
    result jsonb,
    error text
);
CREATE UNIQUE INDEX jobs_one_active ON jobs (repository_id, kind) WHERE status IN ('PENDING','RUNNING');
CREATE INDEX jobs_queue ON jobs (status, id);
CREATE TABLE ai_results (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id bigint NOT NULL,
    team_id bigint NOT NULL,
    item_code varchar(28) NOT NULL,
    provider varchar(20) NOT NULL,
    model varchar(100) NOT NULL,
    prompt_sha256 char(64) NOT NULL,
    result jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (session_id, team_id) REFERENCES team_assessments
);
CREATE TABLE audit_logs (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username varchar(100) NOT NULL REFERENCES accounts,
    class_id bigint REFERENCES classes,
    action varchar(64) NOT NULL,
    subject text NOT NULL,
    detail jsonb NOT NULL DEFAULT '{}',
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_class_time ON audit_logs (class_id, created_at DESC);

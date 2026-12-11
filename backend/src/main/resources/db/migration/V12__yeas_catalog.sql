CREATE TABLE yeas_versions (
    id text PRIMARY KEY,
    rubric_id varchar(40) NOT NULL REFERENCES rubric_versions,
    published boolean NOT NULL DEFAULT false,
    company_count integer NOT NULL CHECK (company_count >= 0),
    UNIQUE (id,rubric_id),
    CHECK (NOT published OR company_count >= 1000)
);

CREATE TABLE yeas_sources (
    id text PRIMARY KEY,
    title text NOT NULL,
    url text NOT NULL
);

CREATE TABLE yeas_criteria (
    version_id text NOT NULL,
    rubric_id varchar(40) NOT NULL,
    code text NOT NULL,
    assessment_code varchar(28),
    checklist_code varchar(32),
    purpose text NOT NULL,
    check_points text NOT NULL,
    pass_condition text NOT NULL,
    improvement_condition text NOT NULL,
    fail_condition text NOT NULL,
    PRIMARY KEY (version_id,code),
    FOREIGN KEY (version_id,rubric_id) REFERENCES yeas_versions(id,rubric_id),
    FOREIGN KEY (rubric_id,assessment_code) REFERENCES rubric_items(rubric_id,code),
    FOREIGN KEY (rubric_id,checklist_code) REFERENCES checklist_items(rubric_id,code),
    CHECK ((assessment_code IS NOT NULL) <> (checklist_code IS NOT NULL)),
    CHECK (code=coalesce(assessment_code,checklist_code))
);

CREATE TABLE yeas_criterion_sources (
    version_id text NOT NULL,
    criterion_code text NOT NULL,
    source_id text NOT NULL REFERENCES yeas_sources,
    PRIMARY KEY (version_id,criterion_code,source_id),
    FOREIGN KEY (version_id,criterion_code) REFERENCES yeas_criteria
);

ALTER TABLE evaluation_sessions ADD COLUMN yeas_version text;
ALTER TABLE evaluation_sessions ADD FOREIGN KEY (yeas_version,rubric_id) REFERENCES yeas_versions(id,rubric_id);

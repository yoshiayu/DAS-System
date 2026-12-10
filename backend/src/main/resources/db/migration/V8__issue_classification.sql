CREATE TABLE issue_classifications (
    repository_id bigint NOT NULL REFERENCES repositories,
    issue_number integer NOT NULL CHECK (issue_number>0),
    category varchar(24) NOT NULL CHECK (category IN ('MANAGEMENT','REQUIREMENTS','BASIC_DESIGN','DETAILED_DESIGN','FEATURE',
        'DATABASE','TEST','BUG','TECHNICAL','QUALITY','DOCUMENTATION','PRESENTATION','UNCLASSIFIED')),
    reviewed_by varchar(100) NOT NULL REFERENCES accounts,
    reviewed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(repository_id,issue_number)
);

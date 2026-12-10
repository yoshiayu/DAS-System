ALTER TABLE students ADD COLUMN year_level smallint CHECK (year_level BETWEEN 1 AND 8);
ALTER TABLE students ADD COLUMN github_user_id bigint CHECK (github_user_id > 0);
ALTER TABLE students ADD COLUMN commit_email varchar(254);
ALTER TABLE students ADD COLUMN responsibility varchar(500);
ALTER TABLE students ADD COLUMN notes varchar(2000);
CREATE UNIQUE INDEX student_github_user_id ON students(class_id,github_user_id) WHERE github_user_id IS NOT NULL;
CREATE UNIQUE INDEX student_commit_email ON students(class_id,lower(commit_email)) WHERE commit_email IS NOT NULL;

ALTER TABLE teams ADD COLUMN development_theme varchar(200);
ALTER TABLE teams ADD COLUMN development_purpose varchar(2000);
ALTER TABLE teams ADD COLUMN start_date date;
ALTER TABLE teams ADD COLUMN end_date date;
ALTER TABLE teams ADD COLUMN difficulty varchar(16) CHECK (difficulty IN ('BEGINNER','INTERMEDIATE','ADVANCED'));
ALTER TABLE teams ADD COLUMN final_ref varchar(100);
ALTER TABLE teams ADD CONSTRAINT team_development_dates CHECK (start_date<=end_date);

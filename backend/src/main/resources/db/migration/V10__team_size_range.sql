ALTER TABLE teams DROP CONSTRAINT teams_format_check;
ALTER TABLE teams ADD CONSTRAINT teams_format_check CHECK (format BETWEEN 1 AND 5);

ALTER TABLE classes ADD COLUMN archived_at timestamptz;

ALTER TABLE accounts ADD COLUMN login_name varchar(100);
UPDATE accounts SET login_name=username;
ALTER TABLE accounts ALTER COLUMN login_name SET NOT NULL;
ALTER TABLE accounts ADD CONSTRAINT accounts_login_name_unique UNIQUE (login_name);
ALTER TABLE accounts ADD COLUMN retired_at timestamptz;
ALTER TABLE accounts ADD COLUMN auth_version bigint NOT NULL DEFAULT 0;

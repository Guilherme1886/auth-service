-- Social login (Google/GitHub): identidades externas + nome de exibição.
-- password vira opcional: usuários OAuth não têm senha local.
ALTER TABLE auth.users ADD COLUMN google_id VARCHAR(255) UNIQUE;
ALTER TABLE auth.users ADD COLUMN github_id VARCHAR(255) UNIQUE;
ALTER TABLE auth.users ADD COLUMN name VARCHAR(255);
ALTER TABLE auth.users ALTER COLUMN password DROP NOT NULL;

-- nexxo-fp: 6e99d31a
CREATE TABLE refresh_families (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    expires_at timestamptz NOT NULL,
    revoked boolean NOT NULL DEFAULT false
);
CREATE INDEX refresh_expiry ON refresh_families(expires_at);
CREATE TABLE refresh_tokens (
    digest bytea PRIMARY KEY,
    family_id uuid NOT NULL REFERENCES refresh_families(id) ON DELETE CASCADE,
    spent boolean NOT NULL DEFAULT false
);
CREATE INDEX refresh_family ON refresh_tokens(family_id);
CREATE UNIQUE INDEX one_current_token ON refresh_tokens(family_id) WHERE NOT spent;

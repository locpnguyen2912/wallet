-- nexxo-fp: 6e99d31a
CREATE TABLE refresh_tokens (
    digest bytea PRIMARY KEY CHECK (octet_length(digest) = 32),
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    expires_at timestamptz NOT NULL
);

CREATE INDEX refresh_expiry ON refresh_tokens(expires_at);
CREATE INDEX refresh_user ON refresh_tokens(user_id);

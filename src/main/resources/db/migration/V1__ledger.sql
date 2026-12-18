-- nexxo-fp: d7156ebe
CREATE TABLE users (
    id uuid PRIMARY KEY,
    email text NOT NULL UNIQUE,
    password_hash text NOT NULL
);

CREATE TABLE accounts (
    id uuid PRIMARY KEY,
    owner_id uuid UNIQUE REFERENCES users(id),
    balance bigint NOT NULL DEFAULT 0,
    CHECK ((owner_id IS NULL) = (id = '00000000-0000-0000-0000-000000000000')),
    CHECK (owner_id IS NULL OR (id = owner_id AND balance >= 0))
);
INSERT INTO accounts(id) VALUES ('00000000-0000-0000-0000-000000000000');

CREATE TABLE transfers (
    id uuid PRIMARY KEY,
    sender_id uuid NOT NULL REFERENCES accounts(id),
    recipient_id uuid NOT NULL REFERENCES accounts(id),
    amount bigint NOT NULL CHECK (amount BETWEEN 1 AND 100000000),
    request_key text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (sender_id, request_key),
    CHECK (sender_id <> recipient_id)
);
CREATE INDEX outgoing_history ON transfers(sender_id, created_at DESC, id DESC);
CREATE INDEX incoming_history ON transfers(recipient_id, created_at DESC, id DESC);

CREATE TABLE entries (
    transfer_id uuid NOT NULL REFERENCES transfers(id),
    account_id uuid NOT NULL REFERENCES accounts(id),
    amount bigint NOT NULL CHECK (amount <> 0),
    PRIMARY KEY (transfer_id, account_id)
);
-- Exactly one debit and one credit can exist. Both are created in the same statement.
CREATE UNIQUE INDEX one_leg_per_sign ON entries(transfer_id, (amount > 0));
CREATE FUNCTION post_entries() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO entries(transfer_id, account_id, amount) VALUES
        (NEW.id, NEW.sender_id, -NEW.amount),
        (NEW.id, NEW.recipient_id, NEW.amount);
    RETURN NEW;
END;
$$;
CREATE TRIGGER post_transfer AFTER INSERT ON transfers
    FOR EACH ROW EXECUTE FUNCTION post_entries();

CREATE FUNCTION reject_rewrite() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Ledger is append-only';
END;
$$;
CREATE TRIGGER immutable_entries BEFORE UPDATE OR DELETE OR TRUNCATE ON entries
    FOR EACH STATEMENT EXECUTE FUNCTION reject_rewrite();
CREATE TRIGGER immutable_transfers BEFORE UPDATE OR DELETE OR TRUNCATE ON transfers
    FOR EACH STATEMENT EXECUTE FUNCTION reject_rewrite();

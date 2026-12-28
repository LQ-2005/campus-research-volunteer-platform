-- C23：外部身份与本地账号的可追溯绑定。
CREATE TABLE oauth_identity (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES account(id) ON DELETE RESTRICT,
    provider varchar(32) NOT NULL,
    subject varchar(255) NOT NULL,
    bound_at timestamptz NOT NULL DEFAULT now(),
    revoked_at timestamptz
);
CREATE UNIQUE INDEX uq_oauth_identity_active ON oauth_identity(provider, subject)
    WHERE revoked_at IS NULL;
CREATE INDEX idx_oauth_identity_account ON oauth_identity(account_id);

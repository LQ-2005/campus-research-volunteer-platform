-- V1 的占位账号没有可验证的邮箱或密码，不能自动转换成登录凭据。
LOCK TABLE account IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM account) THEN
        RAISE EXCEPTION 'Existing V1 accounts require explicit email and role mapping before V2';
    END IF;
END $$;

-- C01
ALTER TABLE account
    DROP COLUMN username,
    DROP COLUMN role,
    ADD COLUMN email_key varchar(254) UNIQUE,
    ADD COLUMN password_hash varchar(255),
    ADD COLUMN notification_email_enc bytea,
    ADD COLUMN email_verified_at timestamptz,
    ADD COLUMN mail_enabled boolean NOT NULL DEFAULT false,
    ADD COLUMN status varchar(16) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'BANNED')),
    ADD CONSTRAINT verified_email_present
        CHECK (email_verified_at IS NULL OR notification_email_enc IS NOT NULL);

-- C02
CREATE TABLE role_assignment (
    account_id uuid NOT NULL REFERENCES account(id) ON DELETE RESTRICT,
    role varchar(24) NOT NULL CHECK (role IN ('PARTICIPANT', 'ORGANIZER', 'ADMIN')),
    status varchar(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'REVOKED')),
    effective_at timestamptz NOT NULL,
    PRIMARY KEY (account_id, role)
);

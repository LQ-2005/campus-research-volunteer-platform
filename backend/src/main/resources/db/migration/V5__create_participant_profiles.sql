-- C01 注册昵称与档案姓名独立。
ALTER TABLE account ADD COLUMN display_name varchar(100);

-- C03 允许逐步补全，读取空档案时无需创建记录。
CREATE TABLE profile (
    account_id uuid PRIMARY KEY REFERENCES account(id) ON DELETE RESTRICT,
    student_no varchar(64),
    name varchar(100),
    phone_cipher bytea,
    class_name varchar(100),
    grade varchar(32),
    major varchar(120),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE profile_tag (
    account_id uuid NOT NULL REFERENCES profile(account_id) ON DELETE RESTRICT,
    kind varchar(16) NOT NULL CHECK (kind IN ('INTEREST', 'SKILL')),
    tag varchar(100) NOT NULL,
    PRIMARY KEY (account_id, kind, tag)
);

-- C04
CREATE TABLE availability (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES profile(account_id) ON DELETE RESTRICT,
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL,
    available boolean NOT NULL DEFAULT true,
    CHECK (starts_at < ends_at)
);
CREATE INDEX idx_availability_account_start ON availability(account_id, starts_at);

-- M08：WL-01 入队尚无报名主键，用候补侧临时授权与逐项快照暂存本次同意范围。
-- 排队期间禁止向组织者披露；补位转入报名、退出或失效时同事务清理。
CREATE TABLE waitlist_consent (
    waitlist_id uuid PRIMARY KEY REFERENCES waitlist_entry(id) ON DELETE CASCADE,
    template_version integer NOT NULL CHECK (template_version > 0),
    granted_at timestamptz NOT NULL
);

CREATE TABLE waitlist_field (
    waitlist_id uuid NOT NULL REFERENCES waitlist_consent(waitlist_id) ON DELETE CASCADE,
    field_code varchar(64) NOT NULL,
    encrypted_value bytea,
    allowed boolean NOT NULL,
    PRIMARY KEY (waitlist_id, field_code)
);

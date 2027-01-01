-- C06 沿用 V3 的 application_mode。C08 的时段唯一约束已提供按活动和时间查询的索引。
ALTER TABLE opportunity
    ADD COLUMN eligibility text,
    ADD COLUMN materials text;

CREATE INDEX opportunity_status_kind_deadline ON opportunity(status, kind, deadline_at, id);
CREATE INDEX opportunity_owner ON opportunity(owner_id);
ALTER TABLE schedule ALTER COLUMN location TYPE text;

-- C07 每个活动保存发布时的模板及其字段规则。
CREATE TABLE template (
    opportunity_id uuid PRIMARY KEY REFERENCES opportunity(id) ON DELETE RESTRICT,
    version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    candidate_pool boolean NOT NULL DEFAULT false,
    consent_notice text,
    data_use_notice text,
    confidentiality_notice text
);

CREATE TABLE template_field (
    opportunity_id uuid NOT NULL REFERENCES template(opportunity_id) ON DELETE RESTRICT,
    purpose varchar(16) NOT NULL CHECK (purpose IN ('PUBLISH', 'APPLY', 'DISCLOSE')),
    field_code varchar(64) NOT NULL,
    required boolean NOT NULL DEFAULT false,
    label varchar(120) NOT NULL,
    data_type varchar(16) NOT NULL CHECK (data_type IN ('STRING', 'TEXT', 'DATE', 'NUMBER', 'ENUM', 'BOOLEAN')),
    PRIMARY KEY (opportunity_id, purpose, field_code)
);

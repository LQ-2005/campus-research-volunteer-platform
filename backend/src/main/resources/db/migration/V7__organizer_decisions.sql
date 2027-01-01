-- C21、C16 的 report_id、application_id 外键随对应业务表创建时补齐。
CREATE TABLE decision (
    id uuid PRIMARY KEY,
    operator_id uuid NOT NULL REFERENCES account(id),
    report_id uuid,
    target_account_id uuid REFERENCES account(id),
    request_id uuid REFERENCES organizer_request(id),
    action varchar(32) NOT NULL,
    reason varchar(500) NOT NULL,
    conclusion text,
    decided_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX decision_operator_time ON decision(operator_id, decided_at);

CREATE TABLE audit_event (
    id uuid PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES account(id),
    decision_id uuid REFERENCES decision(id),
    application_id uuid,
    opportunity_id uuid REFERENCES opportunity(id),
    action varchar(64) NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    result varchar(32) NOT NULL,
    reason varchar(500),
    row_count integer CHECK (row_count >= 0),
    request_id uuid
);
CREATE INDEX audit_event_actor_time ON audit_event(actor_id, occurred_at, id);
CREATE INDEX audit_event_opportunity_time ON audit_event(opportunity_id, occurred_at, id);

-- C17：UC-27 A4 驳回通知。
CREATE TABLE notification (
    id uuid PRIMARY KEY,
    recipient_id uuid NOT NULL REFERENCES account(id),
    event_id uuid NOT NULL,
    type varchar(64) NOT NULL,
    content text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz,
    UNIQUE (event_id, recipient_id)
);
CREATE INDEX notification_recipient_time ON notification(recipient_id, created_at, id);

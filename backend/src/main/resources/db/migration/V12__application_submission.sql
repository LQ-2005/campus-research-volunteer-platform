CREATE TABLE application_value (
    application_id uuid NOT NULL REFERENCES application(id),
    field_code varchar(64) NOT NULL,
    value_text text,
    encrypted_value bytea,
    PRIMARY KEY (application_id, field_code),
    CHECK (num_nonnulls(value_text, encrypted_value) = 1),
    CHECK (field_code <> 'phone' OR encrypted_value IS NOT NULL)
);

CREATE TABLE disclosure (
    application_id uuid PRIMARY KEY REFERENCES application(id),
    granted_at timestamptz NOT NULL,
    template_version integer NOT NULL CHECK (template_version > 0),
    visible_phase varchar(16) NOT NULL,
    retain_until timestamptz NOT NULL CHECK (retain_until > granted_at),
    revoked_at timestamptz
);
CREATE INDEX disclosure_expiry ON disclosure(retain_until, application_id);
CREATE TABLE disclosure_field (
    application_id uuid NOT NULL REFERENCES disclosure(application_id),
    field_code varchar(64) NOT NULL,
    PRIMARY KEY (application_id, field_code)
);

CREATE TABLE idempotency_record (
    actor_id uuid NOT NULL REFERENCES account(id),
    operation varchar(64) NOT NULL,
    resource_id uuid NOT NULL,
    request_key uuid NOT NULL,
    request_hash char(64) NOT NULL,
    http_status smallint NOT NULL,
    response_body jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL CHECK (expires_at >= created_at + interval '24 hours'),
    PRIMARY KEY (actor_id, operation, resource_id, request_key)
);
CREATE INDEX idempotency_expiry ON idempotency_record(expires_at);

CREATE TABLE mail_outbox (
    id uuid PRIMARY KEY,
    notification_id uuid NOT NULL REFERENCES notification(id),
    channel varchar(16) NOT NULL DEFAULT 'EMAIL',
    delivery_key varchar(128) NOT NULL UNIQUE,
    status varchar(24) NOT NULL DEFAULT 'PENDING',
    attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at timestamptz NOT NULL,
    lease_until timestamptz,
    provider_message_id varchar(255),
    error_kind varchar(64),
    UNIQUE (notification_id, channel)
);
CREATE INDEX mail_pending ON mail_outbox(next_attempt_at, id) WHERE status = 'PENDING';

-- 普通报名不得抢占待补位事件对应的空位。
CREATE TABLE promotion_event (
    id uuid PRIMARY KEY,
    opportunity_id uuid NOT NULL REFERENCES opportunity(id),
    application_id uuid UNIQUE REFERENCES application(id),
    invitation_id uuid UNIQUE REFERENCES invitation(id),
    change_id uuid,
    seat_no integer CHECK (seat_no > 0),
    status varchar(16) NOT NULL DEFAULT 'PENDING',
    created_at timestamptz NOT NULL DEFAULT now(),
    result varchar(500),
    CHECK (num_nonnulls(application_id, invitation_id, change_id) = 1),
    CHECK ((change_id IS NULL) = (seat_no IS NULL)),
    UNIQUE (opportunity_id, change_id, seat_no)
);
CREATE INDEX promotion_queue ON promotion_event(opportunity_id, status, created_at, id);

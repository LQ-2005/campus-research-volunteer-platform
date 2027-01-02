-- C10-C12：撤销保留历史，仅终止仍生效的报名、邀请和候补。
CREATE TABLE application (
    id uuid PRIMARY KEY,
    opportunity_id uuid NOT NULL REFERENCES opportunity(id),
    participant_id uuid NOT NULL REFERENCES account(id),
    status varchar(16) NOT NULL CHECK (status IN
        ('PENDING', 'CONFIRMED', 'REJECTED', 'EXPIRED', 'CANCELLED', 'COMPLETED', 'ABSENT', 'INVALIDATED')),
    template_version integer NOT NULL CHECK (template_version > 0),
    submitted_at timestamptz NOT NULL DEFAULT now(),
    deadline timestamptz,
    reason varchar(500)
);
CREATE UNIQUE INDEX application_active ON application(opportunity_id, participant_id)
    WHERE status IN ('PENDING', 'CONFIRMED');
CREATE INDEX application_participant_time ON application(participant_id, submitted_at, id);
CREATE INDEX application_status_time ON application(opportunity_id, status, submitted_at, id);
CREATE INDEX application_pending_deadline ON application(deadline) WHERE status = 'PENDING';
ALTER TABLE audit_event ADD FOREIGN KEY (application_id) REFERENCES application(id);

CREATE TABLE invitation (
    id uuid PRIMARY KEY,
    opportunity_id uuid NOT NULL REFERENCES opportunity(id),
    invitee_id uuid NOT NULL REFERENCES account(id),
    application_id uuid UNIQUE REFERENCES application(id),
    status varchar(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'INVALIDATED')),
    sent_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL CHECK (expires_at > sent_at),
    candidate_summary jsonb
);
CREATE UNIQUE INDEX invitation_pending ON invitation(opportunity_id, invitee_id) WHERE status = 'PENDING';
CREATE INDEX invitation_pending_expiry ON invitation(expires_at) WHERE status = 'PENDING';

CREATE TABLE waitlist_entry (
    id uuid PRIMARY KEY,
    opportunity_id uuid NOT NULL REFERENCES opportunity(id),
    participant_id uuid NOT NULL REFERENCES account(id),
    application_id uuid UNIQUE REFERENCES application(id),
    ticket bigint NOT NULL CHECK (ticket > 0),
    status varchar(16) NOT NULL DEFAULT 'WAITING'
        CHECK (status IN ('WAITING', 'PROMOTED', 'CANCELLED', 'EXPIRED')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    reason varchar(500),
    UNIQUE (opportunity_id, ticket)
);
CREATE UNIQUE INDEX waitlist_waiting ON waitlist_entry(opportunity_id, participant_id) WHERE status = 'WAITING';

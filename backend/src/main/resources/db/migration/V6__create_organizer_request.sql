-- C05 组织者资格申请。驳回后允许重新提交，保留历次申请。
CREATE TABLE organizer_request (
    id uuid PRIMARY KEY,
    applicant_id uuid NOT NULL REFERENCES account(id) ON DELETE RESTRICT,
    description text NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    submitted_at timestamptz NOT NULL DEFAULT now(),
    reviewed_at timestamptz
);

CREATE UNIQUE INDEX organizer_request_one_pending_per_applicant
    ON organizer_request (applicant_id) WHERE status = 'PENDING';

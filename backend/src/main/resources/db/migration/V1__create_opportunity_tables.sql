CREATE TABLE account (
                         id UUID PRIMARY KEY,
                         username VARCHAR(100) NOT NULL UNIQUE,
                         role VARCHAR(30) NOT NULL DEFAULT 'USER',
                         created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE opportunity (
                             id UUID PRIMARY KEY,
                             owner_id UUID NOT NULL REFERENCES account(id),
                             kind VARCHAR(20) NOT NULL,
                             title VARCHAR(200) NOT NULL,
                             description TEXT NOT NULL,
                             status VARCHAR(30) NOT NULL DEFAULT 'RECRUITING',
                             deadline_at TIMESTAMPTZ NOT NULL,
                             capacity INTEGER NOT NULL CHECK (capacity > 0),
                             occupied INTEGER NOT NULL DEFAULT 0 CHECK (occupied >= 0),
                             application_mode VARCHAR(20) NOT NULL DEFAULT 'REVIEW',
                             created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE schedule (
                          id UUID PRIMARY KEY,
                          opportunity_id UUID NOT NULL REFERENCES opportunity(id) ON DELETE CASCADE,
                          starts_at TIMESTAMPTZ NOT NULL,
                          ends_at TIMESTAMPTZ NOT NULL,
                          location VARCHAR(200) NOT NULL,
                          CHECK (ends_at > starts_at)
);

CREATE INDEX idx_opportunity_status_deadline
    ON opportunity(status, deadline_at);
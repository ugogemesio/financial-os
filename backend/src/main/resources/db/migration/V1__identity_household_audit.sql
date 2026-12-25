CREATE TABLE app_user (
    id UUID PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(255),
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_app_user_email UNIQUE (email),
    CONSTRAINT ck_app_user_status CHECK (status IN ('ACTIVE', 'PENDING', 'DISABLED'))
);

CREATE TABLE household (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    default_currency CHAR(3) NOT NULL DEFAULT 'BRL',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE household_member (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    user_id UUID NOT NULL REFERENCES app_user(id),
    role VARCHAR(24) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_household_member UNIQUE (household_id, user_id),
    CONSTRAINT ck_household_member_role CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER', 'VIEWER')),
    CONSTRAINT ck_household_member_status CHECK (status IN ('ACTIVE', 'INVITED', 'REMOVED'))
);
CREATE INDEX ix_household_member_user ON household_member(user_id, status);

CREATE TABLE audit_log (
    id UUID PRIMARY KEY,
    household_id UUID REFERENCES household(id),
    actor_user_id UUID REFERENCES app_user(id),
    action VARCHAR(100) NOT NULL,
    target_type VARCHAR(100),
    target_id VARCHAR(100),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb
);
CREATE INDEX ix_audit_log_household_time ON audit_log(household_id, occurred_at DESC);

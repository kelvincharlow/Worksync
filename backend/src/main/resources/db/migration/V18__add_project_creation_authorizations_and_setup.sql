-- V18 is reserved for Kelvin's P4 project creation authorization and server-owned setup.
-- Keep prior migrations unchanged; P4 state is additive and existing projects are not rewritten.
CREATE TABLE project_creation_authorizations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    issued_by UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('ONE_TIME', 'ONGOING')),
    extent VARCHAR(24) NOT NULL CHECK (extent IN ('FULL_SETUP', 'LIMITED_CREATION')),
    expires_at TIMESTAMPTZ NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMPTZ,
    consumed_at TIMESTAMPTZ,
    consumed_project_id UUID REFERENCES projects(id) ON DELETE RESTRICT,
    CONSTRAINT ck_project_creation_authorization_expiry CHECK (expires_at > created_at),
    CONSTRAINT ck_project_creation_authorization_consumption CHECK (
        (mode = 'ONE_TIME'
            AND ((consumed_at IS NULL AND consumed_project_id IS NULL)
                OR (consumed_at IS NOT NULL AND consumed_project_id IS NOT NULL)))
        OR (mode = 'ONGOING' AND consumed_at IS NULL AND consumed_project_id IS NULL)
    ),
    CONSTRAINT ck_project_creation_authorization_revocation CHECK (
        revoked_at IS NULL OR consumed_at IS NULL
    ),
    CONSTRAINT ux_project_creation_authorization_id_user UNIQUE (id, user_id)
);
CREATE INDEX ix_project_creation_authorizations_user_created
    ON project_creation_authorizations(user_id, created_at DESC);
CREATE INDEX ix_project_creation_authorizations_available
    ON project_creation_authorizations(user_id, expires_at)
    WHERE revoked_at IS NULL AND consumed_at IS NULL;

CREATE TABLE project_setup_states (
    project_id UUID PRIMARY KEY REFERENCES projects(id) ON DELETE RESTRICT,
    creation_authorization_id UUID NOT NULL REFERENCES project_creation_authorizations(id) ON DELETE RESTRICT,
    creation_mode VARCHAR(24) NOT NULL CHECK (creation_mode IN ('FULL_SETUP', 'LIMITED_CREATION')),
    operator_user_id UUID REFERENCES users(id) ON DELETE RESTRICT,
    assignment_generation BIGINT NOT NULL DEFAULT 0 CHECK (assignment_generation >= 0),
    setup_revision BIGINT NOT NULL DEFAULT 1 CHECK (setup_revision > 0),
    owner_may_reassign_operator BOOLEAN NOT NULL DEFAULT TRUE,
    manager_appointment_limit INTEGER CHECK (manager_appointment_limit IS NULL OR manager_appointment_limit >= 0),
    manager_appointments_used INTEGER NOT NULL DEFAULT 0 CHECK (manager_appointments_used >= 0),
    methodology_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    configuration_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_project_setup_operator_generation CHECK (
        operator_user_id IS NULL OR assignment_generation > 0
    )
);
CREATE INDEX ix_project_setup_states_operator
    ON project_setup_states(operator_user_id, project_id)
    WHERE operator_user_id IS NOT NULL;

CREATE TABLE project_creation_idempotency (
    creator_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    idempotency_key UUID NOT NULL,
    request_hash CHAR(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    receipt_id UUID NOT NULL UNIQUE,
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    response_body JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (creator_user_id, idempotency_key)
);
CREATE INDEX ix_project_creation_idempotency_project
    ON project_creation_idempotency(project_id);

CREATE TABLE project_creation_authorization_idempotency (
    admin_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    idempotency_key UUID NOT NULL,
    request_hash CHAR(64) NOT NULL CHECK (request_hash ~ '^[0-9a-f]{64}$'),
    authorization_id UUID NOT NULL REFERENCES project_creation_authorizations(id) ON DELETE RESTRICT,
    response_body JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (admin_user_id, target_user_id, idempotency_key)
);

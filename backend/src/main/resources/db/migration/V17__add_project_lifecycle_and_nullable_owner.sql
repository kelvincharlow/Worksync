-- V17 is reserved for Kelvin's P3 lifecycle/ownership migration, confirmed by the user.
-- Preserve all existing ACTIVE/ARCHIVED ownership and membership rows.
ALTER TABLE projects
    DROP CONSTRAINT projects_status_check,
    DROP CONSTRAINT fk_projects_owner_manager;

ALTER TABLE projects
    ALTER COLUMN owner_user_id DROP NOT NULL;

ALTER TABLE projects
    ADD CONSTRAINT ck_projects_status
        CHECK (status IN ('PENDING_SETUP', 'ACTIVE', 'ARCHIVED', 'CANCELLED')),
    ADD CONSTRAINT ck_projects_owner_lifecycle
        CHECK (owner_user_id IS NOT NULL OR status IN ('PENDING_SETUP', 'CANCELLED')),
    ADD CONSTRAINT fk_projects_owner_manager
        FOREIGN KEY (id, owner_user_id, owner_membership_role)
        REFERENCES project_members(project_id, user_id, role)
        ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED;

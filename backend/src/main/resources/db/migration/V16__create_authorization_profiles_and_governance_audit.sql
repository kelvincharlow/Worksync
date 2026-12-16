-- V16 reserved for Kelvin P2, confirmed with Phoebe on 2026-12-16.
-- Empty configuration preserves P1 code-owned compatibility defaults.
CREATE TABLE authorization_policies (
 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
 project_id UUID REFERENCES projects(id) ON DELETE CASCADE,
 kind VARCHAR(16) NOT NULL CHECK(kind IN ('PROFILE','BUNDLE','CEILING')),
 policy_key VARCHAR(200) NOT NULL CHECK(btrim(policy_key)<>''),
 state VARCHAR(16) NOT NULL DEFAULT 'ENABLED' CHECK(state IN ('ENABLED','DISABLED','RETIRED')),
 inherit BOOLEAN NOT NULL DEFAULT FALSE,
 revision BIGINT NOT NULL DEFAULT 1 CHECK(revision>0),
 CHECK(kind<>'PROFILE' OR policy_key IN ('MANAGER','TECHNICAL_LEAD','DEVELOPER','QA_TESTER','VIEWER')),
 CHECK(kind<>'CEILING' OR policy_key='ALL'),
 CHECK(kind<>'BUNDLE' OR project_id IS NOT NULL),
 CHECK(kind='PROFILE' OR inherit=FALSE),
 CHECK(kind='BUNDLE' OR state='ENABLED'),
 UNIQUE NULLS NOT DISTINCT(project_id,kind,policy_key),
 UNIQUE(project_id,id),
 UNIQUE(project_id,id,kind)
);
CREATE TABLE authorization_policy_grants (
 policy_id UUID NOT NULL REFERENCES authorization_policies(id) ON DELETE CASCADE,
 action VARCHAR(64) NOT NULL CHECK(action IN ('VIEW_GOVERNANCE_AUDIT','VERIFY_DESIGNATED_BUG','VIEW_INTERNAL_WORK','CREATE_EPIC','CREATE_STORY','CREATE_TASK','UPDATE_ASSIGNED_WORK','ASSIGN_WORK','REPORT_BUG','TRIAGE_BUG','DESIGNATE_BUG_VERIFIER','VIEW_PROJECT_TEAM','UPDATE_PROJECT_DETAILS','SELECT_ELIGIBLE_USERS','ADD_PROJECT_MEMBER','UPDATE_PROJECT_MEMBER','REMOVE_PROJECT_MEMBER','VIEW_PROJECT_CONFIGURATION','UPDATE_PROJECT_CONFIGURATION','VIEW_PROJECT_MILESTONES','CREATE_PROJECT_MILESTONE','UPDATE_PROJECT_MILESTONE','VIEW_PROJECT_PREFERENCES','UPDATE_PROJECT_PREFERENCES')),
 scope VARCHAR(16) NOT NULL CHECK(scope IN ('OWN','ASSIGNED','PROJECT')),
 authority VARCHAR(16) NOT NULL CHECK(authority='EXERCISE'),
 PRIMARY KEY(policy_id,action,scope,authority)
);
CREATE TABLE authorization_bundle_assignments (
 project_id UUID NOT NULL,
 user_id UUID NOT NULL,
 bundle_id UUID NOT NULL,
 kind VARCHAR(16) NOT NULL DEFAULT 'BUNDLE' CHECK(kind='BUNDLE'),
 PRIMARY KEY(project_id,user_id,bundle_id),
 FOREIGN KEY(project_id,user_id) REFERENCES project_members(project_id,user_id) ON DELETE CASCADE,
 FOREIGN KEY(project_id,bundle_id,kind) REFERENCES authorization_policies(project_id,id,kind) ON DELETE CASCADE
);
CREATE TABLE authorization_administration_grants (
 project_id UUID NOT NULL,
 user_id UUID NOT NULL,
 action VARCHAR(64) NOT NULL CHECK(action IN ('VIEW_GOVERNANCE_AUDIT','VERIFY_DESIGNATED_BUG','VIEW_INTERNAL_WORK','CREATE_EPIC','CREATE_STORY','CREATE_TASK','UPDATE_ASSIGNED_WORK','ASSIGN_WORK','REPORT_BUG','TRIAGE_BUG','DESIGNATE_BUG_VERIFIER','VIEW_PROJECT_TEAM','UPDATE_PROJECT_DETAILS','SELECT_ELIGIBLE_USERS','ADD_PROJECT_MEMBER','UPDATE_PROJECT_MEMBER','REMOVE_PROJECT_MEMBER','VIEW_PROJECT_CONFIGURATION','UPDATE_PROJECT_CONFIGURATION','VIEW_PROJECT_MILESTONES','CREATE_PROJECT_MILESTONE','UPDATE_PROJECT_MILESTONE','VIEW_PROJECT_PREFERENCES','UPDATE_PROJECT_PREFERENCES')),
 scope VARCHAR(16) NOT NULL CHECK(scope IN ('OWN','ASSIGNED','PROJECT')),
 authority VARCHAR(16) NOT NULL CHECK(authority IN ('GRANT','MANAGE_REVOKE')),
 PRIMARY KEY(project_id,user_id,action,scope,authority),
 FOREIGN KEY(project_id,user_id) REFERENCES project_members(project_id,user_id) ON DELETE CASCADE
);
CREATE TABLE authorization_governance_audit (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 project_id UUID,
 actor_id UUID NOT NULL,
 event VARCHAR(64) NOT NULL,
 target VARCHAR(200) NOT NULL,
 before_value JSONB NOT NULL,
 after_value JSONB NOT NULL,
 reason VARCHAR(1000) NOT NULL CHECK(btrim(reason)<>''),
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
-- Audit identifiers deliberately have no deletion cascade or confidential work payload.
CREATE INDEX ix_authorization_audit_project ON authorization_governance_audit(project_id,id DESC);
CREATE FUNCTION authorization_audit_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Governance audit is append-only'; END $$;
CREATE TRIGGER authorization_audit_immutable BEFORE UPDATE OR DELETE ON authorization_governance_audit
 FOR EACH ROW EXECUTE FUNCTION authorization_audit_append_only();

-- Projects V2: methodology is create-time/read-only; Agile activation is not implemented.
ALTER TABLE projects
    ADD COLUMN methodology VARCHAR(32) NOT NULL DEFAULT 'SIMPLE_TASKING',
    ADD CONSTRAINT ck_projects_methodology CHECK (methodology = 'SIMPLE_TASKING');

-- Preserve optional types/views, archived status, timestamps and all historical records.
INSERT INTO project_enabled_work_types (project_id, work_type)
SELECT p.id, t.work_type FROM projects p
CROSS JOIN (VALUES ('TASK'), ('BUG')) AS t(work_type)
ON CONFLICT (project_id, work_type) DO NOTHING;

-- Compatibility: preserve the four creation types previously available through M3.
-- Views remain opt-in. New projects initialize TASK/BUG in their creation transaction.
INSERT INTO project_enabled_work_types (project_id, work_type)
SELECT p.id, t.work_type FROM projects p
CROSS JOIN (VALUES ('EPIC'), ('STORY'), ('TASK'), ('BUG')) AS t(work_type)
ON CONFLICT (project_id, work_type) DO NOTHING;

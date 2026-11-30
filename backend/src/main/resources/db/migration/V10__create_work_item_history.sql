-- V10: Append-only work item and bug lifecycle history
CREATE TABLE work_item_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE RESTRICT,
    work_item_id UUID NOT NULL REFERENCES work_items(id) ON DELETE RESTRICT,
    actor_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    action VARCHAR(64) NOT NULL CHECK (btrim(action) <> ''),
    old_value VARCHAR(128),
    new_value VARCHAR(128),
    details TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_work_item_history_item
    ON work_item_history(project_id, work_item_id, created_at);

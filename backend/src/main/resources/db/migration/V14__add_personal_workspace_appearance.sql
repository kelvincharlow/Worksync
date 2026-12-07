-- Appearance belongs to the existing per-project/per-member preference row.
-- Preserve all saved workspace choices, filters, timestamps and membership constraints.
ALTER TABLE project_workspace_preferences
 ADD COLUMN card_palette VARCHAR(16) NOT NULL DEFAULT 'DEFAULT',
 ADD COLUMN density VARCHAR(16) NOT NULL DEFAULT 'COMPACT',
 ADD CONSTRAINT ck_preference_card_palette CHECK (card_palette IN ('DEFAULT','OCEAN','FOREST','SUNSET')),
 ADD CONSTRAINT ck_preference_density CHECK (density IN ('COMPACT','COMFORTABLE'));

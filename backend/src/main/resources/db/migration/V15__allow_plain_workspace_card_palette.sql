-- Extend the allowed personal palette values without rewriting any saved preferences.
ALTER TABLE project_workspace_preferences DROP CONSTRAINT ck_preference_card_palette;
ALTER TABLE project_workspace_preferences ADD CONSTRAINT ck_preference_card_palette
 CHECK (card_palette IN ('DEFAULT','PLAIN','OCEAN','FOREST','SUNSET'));

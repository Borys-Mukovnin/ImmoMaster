-- Module: admin
-- add revision username
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- F-81: every Envers revision records who made the change (login of the acting user, or 'system'
-- for scheduler/startup changes). Nullable: revisions written before this migration have no user.
ALTER TABLE revinfo ADD COLUMN username VARCHAR(100);

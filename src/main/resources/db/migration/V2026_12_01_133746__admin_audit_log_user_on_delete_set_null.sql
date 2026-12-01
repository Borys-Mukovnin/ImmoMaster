-- Module: admin
-- audit log user on delete set null
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- F-81 / 3.7: audit entries outlive the user account they reference (accounts are deleted 12 months after
-- deactivation, see docs/decisions/2026-12-01-admin-retention-purge-without-confirmation.md, added in this
-- PR). Deleting an account keeps its audit entries and only removes the link.
ALTER TABLE audit_log DROP CONSTRAINT audit_log_app_user_id_fkey;
ALTER TABLE audit_log
  ADD CONSTRAINT fk_audit_log_app_user FOREIGN KEY (app_user_id) REFERENCES app_user (id) ON DELETE SET NULL;

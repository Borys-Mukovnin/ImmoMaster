-- Module: admin
-- Postponed anonymization of a former tenant (F-82, UC-15 alternative 3a): an administrator keeps a
-- due person off the deletion run until a follow-up date, with a reason (e.g. a pending court case).
-- The reason may contain personal data: the row is deleted when the person is anonymized, and the
-- reason never goes into audit_log or deletion_run.details. One row per person; person_id refers to
-- masterdata's person without a foreign key (no constraints across modules).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE deletion_postponement
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  person_id       BIGINT        NOT NULL,
  reason          VARCHAR(500)  NOT NULL,
  follow_up_date  DATE          NOT NULL,
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  version         BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_deletion_postponement_person UNIQUE (person_id),
  CONSTRAINT ck_deletion_postponement_reason CHECK (length(btrim(reason)) > 0)
);

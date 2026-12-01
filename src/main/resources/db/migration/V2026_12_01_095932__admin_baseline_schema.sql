-- Module: admin
-- Baseline schema from spec 2.3 (ER model part 2, entity table 2.3.2): users, audit log, system parameters,
-- text blocks, deletion runs. Roles are the enum common.security.Role (E-13), so there is no role table.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE app_user
(
  id                     BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  login                  VARCHAR(100) NOT NULL,
  -- BCrypt hash (F-80).
  password_hash          VARCHAR(100) NOT NULL,
  display_name           VARCHAR(200),
  role                   VARCHAR(20)  NOT NULL,
  active                 BOOLEAN      NOT NULL DEFAULT TRUE,
  failed_login_attempts  INTEGER      NOT NULL DEFAULT 0,
  locked_at              TIMESTAMPTZ,
  deactivated_on         DATE,
  created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by             VARCHAR(100),
  modified_at            TIMESTAMPTZ,
  modified_by            VARCHAR(100),
  version                BIGINT       NOT NULL DEFAULT 0,
  CONSTRAINT uq_app_user_login UNIQUE (login),
  CONSTRAINT ck_app_user_role CHECK (role IN ('ADMIN', 'CLERK', 'MANAGEMENT')),
  CONSTRAINT ck_app_user_failed_login_attempts CHECK (failed_login_attempts >= 0)
);

-- F-81: logins, releases, exports, deletions (beyond the Envers history). Append-only; no version.
CREATE TABLE audit_log
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  -- NULL for system actions (scheduler) and failed logins with unknown user.
  app_user_id  BIGINT       REFERENCES app_user (id),
  occurred_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
  action       VARCHAR(50)  NOT NULL,
  object_type  VARCHAR(100),
  object_id    VARCHAR(100),
  details      JSONB
);
CREATE INDEX ix_audit_log_occurred_at ON audit_log (occurred_at);
CREATE INDEX ix_audit_log_object ON audit_log (object_type, object_id);

-- F-84: key-value parameters (seeded separately).
CREATE TABLE system_parameter
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  param_key    VARCHAR(100)  NOT NULL,
  param_value  TEXT          NOT NULL,
  description  VARCHAR(1000),
  created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_system_parameter_key UNIQUE (param_key)
);

-- F-84: letter text blocks with placeholders.
CREATE TABLE text_block
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  block_key    VARCHAR(100)  NOT NULL,
  content      TEXT          NOT NULL,
  description  VARCHAR(1000),
  created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_text_block_key UNIQUE (block_key)
);

-- F-82: deletion runs (detection -> proposal list -> admin confirmation -> anonymization).
CREATE TABLE deletion_run
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  detected_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
  status          VARCHAR(20)  NOT NULL DEFAULT 'PROPOSED',
  confirmed_at    TIMESTAMPTZ,
  confirmed_by    VARCHAR(100),
  affected_count  INTEGER      NOT NULL DEFAULT 0,
  details         JSONB,
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT       NOT NULL DEFAULT 0,
  CONSTRAINT ck_deletion_run_status CHECK (status IN ('PROPOSED', 'CONFIRMED', 'EXECUTED', 'CANCELLED'))
);

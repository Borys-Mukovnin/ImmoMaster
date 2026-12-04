-- Module: costs
-- Name and description of allocation keys are now editable (E-19), and they appear in the settlement
-- letter, so allocation keys are audited like the other financial entities (F-81).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE allocation_key_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  code VARCHAR(10), name VARCHAR(200), allocation_method VARCHAR(10), description VARCHAR(1000),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

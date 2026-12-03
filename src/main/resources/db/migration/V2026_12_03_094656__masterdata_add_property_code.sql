-- Module: masterdata
-- Business key of a property (Liegenschaftskürzel), the reference in the CSV import (5.1, F-83).
-- Existing rows, and inserts without a code, get a generated one (L-1, L-2, …).
-- Unique ignoring case, so "FI31" and "fi31" can't both exist.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE SEQUENCE property_code_seq;

ALTER TABLE property
  ADD COLUMN code VARCHAR(30) NOT NULL DEFAULT 'L-' || nextval('property_code_seq');

ALTER SEQUENCE property_code_seq OWNED BY property.code;

CREATE UNIQUE INDEX uq_property_code ON property (lower(code));

ALTER TABLE property_aud ADD COLUMN code VARCHAR(30);

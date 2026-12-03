-- Module: masterdata
-- Business key of a person (Personennummer), the reference in the CSV import (5.1, F-83).
-- Existing rows, and inserts without a number, get a generated one (P-1001, P-1002, …). Starting at 1001
-- keeps the numbers sortable as text for the expected 1,000 persons (3.4).
-- Unique ignoring case, like the property code.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE SEQUENCE person_number_seq START WITH 1001;

ALTER TABLE person
  ADD COLUMN person_number VARCHAR(30) NOT NULL DEFAULT 'P-' || nextval('person_number_seq');

ALTER SEQUENCE person_number_seq OWNED BY person.person_number;

CREATE UNIQUE INDEX uq_person_number ON person (lower(person_number));

ALTER TABLE person_aud ADD COLUMN person_number VARCHAR(30);

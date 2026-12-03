-- Module: masterdata
-- BR-01: the code of a rental unit is unique per property ignoring case, as for property.code, so "G1" and "g1"
-- can't both exist and the CSV import (F-83) always finds exactly one unit. Replaces the case-sensitive constraint.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE rental_unit DROP CONSTRAINT uq_rental_unit_property_code;

CREATE UNIQUE INDEX uq_rental_unit_property_code ON rental_unit (property_id, lower(code));

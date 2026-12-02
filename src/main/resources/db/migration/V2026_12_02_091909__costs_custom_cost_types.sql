-- Module: costs
-- Custom cost types (F-30 "erweiterbar"): a cost type without a § 2 BetrKV number.
-- The existing CHECK (1..17) and UNIQUE constraint on betrkv_number already allow NULL in PostgreSQL,
-- so only NOT NULL is dropped. Names must be unique regardless of case (F-30).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE cost_type ALTER COLUMN betrkv_number DROP NOT NULL;

CREATE UNIQUE INDEX uq_cost_type_name_ci ON cost_type (lower(name));

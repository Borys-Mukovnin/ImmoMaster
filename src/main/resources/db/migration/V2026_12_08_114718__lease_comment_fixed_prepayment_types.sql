-- Module: lease
-- comment fixed prepayment types
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- F-11, NF-14: the three prepayment types are fixed in Release 1 (decision on #271).
COMMENT ON CONSTRAINT ck_rent_component_type ON rent_component IS
  'Fixed in R1, catalog in R2: docs/decisions/2026-12-07-lease-prepayment-types-fixed-in-r1.md';

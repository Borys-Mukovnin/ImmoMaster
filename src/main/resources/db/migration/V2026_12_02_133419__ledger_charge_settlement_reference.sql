-- Module: ledger
-- charge settlement reference
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- F-25, F-46: settlement bookings (origin SETTLEMENT) remember the settlement period and release they
-- belong to, so a re-release books only the difference and the period's own bookings can be told apart
-- (decision 2026-12-01-ledger-negative-charges-and-reference-date, rules 3, 5, 6). The period is
-- settlement's record, referenced by ID only (no foreign key across modules).
ALTER TABLE charge
  ADD COLUMN settlement_period_id BIGINT,
  ADD COLUMN release_number INTEGER,
  ADD CONSTRAINT ck_charge_settlement_reference CHECK (
    (origin = 'SETTLEMENT') = (settlement_period_id IS NOT NULL AND release_number IS NOT NULL)),
  ADD CONSTRAINT ck_charge_release_number CHECK (release_number IS NULL OR release_number >= 1);

CREATE INDEX ix_charge_settlement_period ON charge (lease_id, settlement_period_id)
  WHERE settlement_period_id IS NOT NULL;

ALTER TABLE charge_aud
  ADD COLUMN settlement_period_id BIGINT,
  ADD COLUMN release_number INTEGER;

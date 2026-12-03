-- Module: settlement
-- Warnings of the pre-check (F-41) that the user confirmed for the period, e.g. a cost item with 0 €:
-- the confirmed warning keys (one per line, sorted), who confirmed them and when. A calculation is only
-- possible when every current warning is among them. Keys name the thing they warn about (e.g. the cost
-- item), so a confirmation stays valid across recalculations but never covers a new warning.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN precheck_confirmed_warnings TEXT,
  ADD COLUMN precheck_confirmed_by       VARCHAR(100),
  ADD COLUMN precheck_confirmed_at       TIMESTAMPTZ;

ALTER TABLE settlement_period_aud
  ADD COLUMN precheck_confirmed_warnings TEXT,
  ADD COLUMN precheck_confirmed_by       VARCHAR(100),
  ADD COLUMN precheck_confirmed_at       TIMESTAMPTZ;

-- Module: settlement
-- Whether the control totals (R-13) of the period's current calculation are met. The calculation sets it;
-- a release is only possible if it is true (UC-10 4b: a period can be CALCULATED with violated control
-- totals, but cannot be released). Every reset to OPEN clears it.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN control_totals_passed BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE settlement_period_aud ADD COLUMN control_totals_passed BOOLEAN;

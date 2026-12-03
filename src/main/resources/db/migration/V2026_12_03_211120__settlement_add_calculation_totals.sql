-- Module: settlement
-- F-44, R-13, UC-10 step 4 (figure 6): totals and control totals of the current calculation, so the result
-- overview can be shown again after the run. NULL while the period is OPEN.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN tenant_cost_share     NUMERIC(14, 2),
  ADD COLUMN vacancy_share         NUMERIC(24, 10),
  ADD COLUMN prepayments_paid      NUMERIC(14, 2),
  ADD COLUMN balance_total         NUMERIC(14, 2),
  ADD COLUMN rounding_difference   NUMERIC(24, 10),
  ADD COLUMN max_line_deviation    NUMERIC(24, 10),
  ADD COLUMN unit_checks_passed    INTEGER,
  ADD COLUMN unit_checks_total     INTEGER,
  ADD COLUMN share_checks_passed   INTEGER,
  ADD COLUMN share_checks_total    INTEGER,
  ADD COLUMN control_problems      VARCHAR(4000);

ALTER TABLE settlement_period_aud
  ADD COLUMN tenant_cost_share     NUMERIC(14, 2),
  ADD COLUMN vacancy_share         NUMERIC(24, 10),
  ADD COLUMN prepayments_paid      NUMERIC(14, 2),
  ADD COLUMN balance_total         NUMERIC(14, 2),
  ADD COLUMN rounding_difference   NUMERIC(24, 10),
  ADD COLUMN max_line_deviation    NUMERIC(24, 10),
  ADD COLUMN unit_checks_passed    INTEGER,
  ADD COLUMN unit_checks_total     INTEGER,
  ADD COLUMN share_checks_passed   INTEGER,
  ADD COLUMN share_checks_total    INTEGER,
  ADD COLUMN control_problems      VARCHAR(4000);

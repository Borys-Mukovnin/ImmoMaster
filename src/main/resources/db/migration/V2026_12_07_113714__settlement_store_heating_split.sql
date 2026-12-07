-- Module: settlement
-- R-07, F-45, F-46: the heating cost split the period was calculated with. The letters and the result overview
-- show it, so a later change of the property's consumption share or base-cost key, or of the heating costs,
-- can't contradict the stored results. The other amounts of the split follow from these four values; the
-- costs are unrounded intermediate values (R-12).
-- heating_split_recorded = FALSE: OPEN, or calculated before this migration (the split is then read live).
-- TRUE with empty columns: calculated without heating costs.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN heating_split_recorded    BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN heating_fuel_costs        NUMERIC(24, 10),
  ADD COLUMN heating_ancillary_costs   NUMERIC(24, 10),
  ADD COLUMN heating_consumption_share NUMERIC(5, 2),
  ADD COLUMN heating_base_cost_key     VARCHAR(3),
  ADD CONSTRAINT ck_settlement_period_heating_split CHECK (
    num_nulls(heating_fuel_costs, heating_ancillary_costs, heating_consumption_share, heating_base_cost_key)
      IN (0, 4)
    AND (heating_split_recorded OR heating_fuel_costs IS NULL)
    AND (heating_consumption_share IS NULL OR heating_consumption_share BETWEEN 50 AND 70)
    AND (heating_base_cost_key IS NULL OR heating_base_cost_key IN ('AGT', 'NHN')));

ALTER TABLE settlement_period_aud
  ADD COLUMN heating_split_recorded    BOOLEAN,
  ADD COLUMN heating_fuel_costs        NUMERIC(24, 10),
  ADD COLUMN heating_ancillary_costs   NUMERIC(24, 10),
  ADD COLUMN heating_consumption_share NUMERIC(5, 2),
  ADD COLUMN heating_base_cost_key     VARCHAR(3);

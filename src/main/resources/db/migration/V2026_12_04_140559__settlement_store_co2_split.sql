-- Module: settlement
-- R-09, F-45, F-46: the CO2 split the period was calculated with. The letters show it, so a later change of the
-- tiers (F-84), the living area or the fuel type can't contradict the stored results.
-- co2_split_recorded = FALSE: OPEN, or calculated before this migration (the letters then read the split live).
-- TRUE with empty columns: calculated without CO2 costs. The landlord's and tenants' parts follow from these values.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN co2_split_recorded         BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN co2_amount                 NUMERIC(14, 2),
  ADD COLUMN co2_emissions_kg           NUMERIC(24, 10),
  ADD COLUMN co2_specific_emissions     NUMERIC(24, 10),
  ADD COLUMN co2_landlord_share_percent NUMERIC(5, 2),
  ADD CONSTRAINT ck_settlement_period_co2_split CHECK (
    num_nulls(co2_amount, co2_emissions_kg, co2_specific_emissions, co2_landlord_share_percent) IN (0, 4)
    AND (co2_split_recorded OR co2_amount IS NULL));

ALTER TABLE settlement_period_aud
  ADD COLUMN co2_split_recorded         BOOLEAN,
  ADD COLUMN co2_amount                 NUMERIC(14, 2),
  ADD COLUMN co2_emissions_kg           NUMERIC(24, 10),
  ADD COLUMN co2_specific_emissions     NUMERIC(24, 10),
  ADD COLUMN co2_landlord_share_percent NUMERIC(5, 2);

-- Module: settlement
-- Settlement lines also hold the heating and CO2 parts (R-07, R-09), which belong to no cost item: the kind
-- of line, and the allocation key code for the letter's table (F-45). Cost item lines keep their cost item;
-- the other kinds have none and occur at most once per party settlement.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_line
  ALTER COLUMN cost_item_id DROP NOT NULL,
  ADD COLUMN line_kind VARCHAR(20) NOT NULL DEFAULT 'COST_ITEM',
  ADD COLUMN key_code  VARCHAR(10),
  ADD CONSTRAINT ck_settlement_line_kind
    CHECK (line_kind IN ('COST_ITEM', 'HEATING_BASE', 'HEATING_CONSUMPTION', 'CO2_BASE', 'CO2_CONSUMPTION')),
  ADD CONSTRAINT ck_settlement_line_cost_item
    CHECK ((line_kind = 'COST_ITEM') = (cost_item_id IS NOT NULL));

CREATE UNIQUE INDEX uq_settlement_line_kind ON settlement_line (party_settlement_id, line_kind)
  WHERE cost_item_id IS NULL;

ALTER TABLE settlement_line_aud
  ADD COLUMN line_kind VARCHAR(20),
  ADD COLUMN key_code  VARCHAR(10);

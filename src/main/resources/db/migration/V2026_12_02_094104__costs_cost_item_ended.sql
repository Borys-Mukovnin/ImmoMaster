-- Module: costs
-- F-31 "Positionen können jahresbezogen … beendet werden": an ended cost item stays in its year (and is
-- settled there with its invoices) but is not copied into the next year (decision on #65).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE cost_item ADD COLUMN ended BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE cost_item_aud ADD COLUMN ended BOOLEAN;

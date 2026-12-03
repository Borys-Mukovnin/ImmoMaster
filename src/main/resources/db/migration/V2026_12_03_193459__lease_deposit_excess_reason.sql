-- Module: lease
-- BR-05 / E-22 / T-22: a deposit above 3 net base rents of a residential lease is saved only with a reason.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE deposit ADD COLUMN excess_reason VARCHAR(500);
ALTER TABLE deposit_aud ADD COLUMN excess_reason VARCHAR(500);

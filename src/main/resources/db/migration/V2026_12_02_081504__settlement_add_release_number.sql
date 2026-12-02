-- Module: settlement
-- Release counter per settlement period and the letter version per party (F-46, F-25, UC-10 5a).
-- release_number is the n-th release of the period (0 = never released). The ledger booking uses it as
-- idempotency key (F-25), and the letters of a release carry it as their version (F-46). It is NOT the
-- optimistic-lock column "version", which changes on every update.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

ALTER TABLE settlement_period
  ADD COLUMN release_number INTEGER NOT NULL DEFAULT 0,
  ADD CONSTRAINT ck_settlement_period_release_number CHECK (release_number >= 0);

-- Release number of the last letter generated for this party; NULL while no letter exists.
ALTER TABLE party_settlement
  ADD COLUMN letter_version INTEGER,
  ADD CONSTRAINT ck_party_settlement_letter_version CHECK (letter_version IS NULL OR letter_version >= 1);

ALTER TABLE settlement_period_aud ADD COLUMN release_number INTEGER;
ALTER TABLE party_settlement_aud ADD COLUMN letter_version INTEGER;

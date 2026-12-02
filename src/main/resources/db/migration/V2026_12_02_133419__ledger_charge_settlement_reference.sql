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

-- One row per booked release (rule 6), also when a release books no difference: the idempotency key
-- (lease, period, release) and the period's dates, so the period's own bookings can be told apart (rule 3).
CREATE TABLE settlement_booking
(
  id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id              BIGINT         NOT NULL REFERENCES lease (id),
  settlement_period_id  BIGINT         NOT NULL,
  release_number        INTEGER        NOT NULL,
  period_start          DATE           NOT NULL,
  period_end            DATE           NOT NULL,
  -- R-11 sign: > 0 credit for the tenant, < 0 amount due; 0 also for a reversal.
  balance               NUMERIC(14, 2) NOT NULL,
  -- The lease is no longer part of the re-released period: result and closing are reversed.
  reversed              BOOLEAN        NOT NULL DEFAULT FALSE,
  -- The day the release was booked; the first release's day fixes the period's values (rule 3).
  booked_on             DATE           NOT NULL,
  created_at            TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by            VARCHAR(100),
  modified_at           TIMESTAMPTZ,
  modified_by           VARCHAR(100),
  version               BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT uq_settlement_booking UNIQUE (lease_id, settlement_period_id, release_number),
  CONSTRAINT ck_settlement_booking_release CHECK (release_number >= 1),
  CONSTRAINT ck_settlement_booking_period CHECK (period_end >= period_start)
);

CREATE TABLE settlement_booking_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, settlement_period_id BIGINT, release_number INTEGER, period_start DATE, period_end DATE,
  balance NUMERIC(14, 2), reversed BOOLEAN, booked_on DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

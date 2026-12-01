-- Module: ledger
-- Baseline schema from spec 2.3 (ER model part 1, entity table 2.3.1): charges, payments, payment allocations.
-- The sum rules (Σ allocations <= payment amount, Σ per charge <= charge amount) are checked in the service.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE charge
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id     BIGINT         NOT NULL REFERENCES lease (id),
  -- YearMonth, stored as the first day of the month.
  month        DATE           NOT NULL,
  due_date     DATE           NOT NULL,
  charge_type  VARCHAR(30)    NOT NULL,
  -- May be negative for CORRECTION (BR-09) and SETTLEMENT (credit) charges.
  amount       NUMERIC(14, 2) NOT NULL,
  origin       VARCHAR(20)    NOT NULL,
  created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_charge_month CHECK (EXTRACT(DAY FROM month) = 1),
  -- Rent component types, plus SETTLEMENT_BALANCE for the settlement result (credit < 0, amount due > 0).
  CONSTRAINT ck_charge_type CHECK (charge_type IN
    ('BASE_RENT', 'ADDITIONAL_RENT', 'PREPAYMENT_OPERATING', 'PREPAYMENT_HEATING', 'PREPAYMENT_UTILITIES',
     'SETTLEMENT_BALANCE')),
  CONSTRAINT ck_charge_origin CHECK (origin IN ('MONTHLY', 'SETTLEMENT', 'CORRECTION')),
  CONSTRAINT ck_charge_monthly_amount CHECK (origin <> 'MONTHLY' OR amount >= 0)
);
-- Spec 2.3.1: UNIQUE (lease, month, type, origin). Restricted to MONTHLY, because the ledger decision
-- 2026-11-30-ledger-retroactive-corrections books every retroactive change as an additional CORRECTION
-- line, so several corrections (and settlement reversals) per month and type are legitimate.
CREATE UNIQUE INDEX uq_charge_monthly ON charge (lease_id, month, charge_type) WHERE origin = 'MONTHLY';
CREATE INDEX ix_charge_lease_month ON charge (lease_id, month);

CREATE TABLE payment
(
  id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  -- NULL = not yet assigned to a lease ("open", F-21).
  lease_id         BIGINT         REFERENCES lease (id),
  payment_date     DATE           NOT NULL,
  amount           NUMERIC(14, 2) NOT NULL,
  -- AES-256-GCM ciphertext (AttributeConverter in common).
  payer_iban       TEXT,
  remittance_info  VARCHAR(500),
  source           VARCHAR(20)    NOT NULL DEFAULT 'MANUAL',
  created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by       VARCHAR(100),
  modified_at      TIMESTAMPTZ,
  modified_by      VARCHAR(100),
  version          BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_payment_amount CHECK (amount > 0),
  CONSTRAINT ck_payment_source CHECK (source IN ('MANUAL', 'CAMT'))
);
CREATE INDEX ix_payment_lease ON payment (lease_id);
CREATE INDEX ix_payment_open ON payment (payment_date) WHERE lease_id IS NULL;

CREATE TABLE payment_allocation
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  payment_id   BIGINT         NOT NULL REFERENCES payment (id),
  charge_id    BIGINT         NOT NULL REFERENCES charge (id),
  amount       NUMERIC(14, 2) NOT NULL,
  created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_payment_allocation_amount CHECK (amount > 0)
);
CREATE INDEX ix_payment_allocation_payment ON payment_allocation (payment_id);
CREATE INDEX ix_payment_allocation_charge ON payment_allocation (charge_id);

-- Envers audit tables (F-81).
CREATE TABLE charge_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, month DATE, due_date DATE, charge_type VARCHAR(30), amount NUMERIC(14, 2), origin VARCHAR(20),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE payment_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, payment_date DATE, amount NUMERIC(14, 2), payer_iban TEXT, remittance_info VARCHAR(500),
  source VARCHAR(20),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE payment_allocation_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  payment_id BIGINT, charge_id BIGINT, amount NUMERIC(14, 2),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

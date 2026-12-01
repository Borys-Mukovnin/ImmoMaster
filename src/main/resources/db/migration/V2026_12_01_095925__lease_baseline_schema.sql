-- Module: lease
-- Baseline schema from spec 2.3 (ER model part 1, entity table 2.3.1): lease, parties, lease units,
-- condition periods, rent components, deposit and deposit payments.
-- Lease status (2.3.3) is derived from the data and therefore not stored; only the draft flag is.
-- Vacancy is derived from missing lease units and never stored (E-10).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- Needed for exclusion constraints that combine "=" on an id with "&&" on a daterange.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE lease
(
  id                       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_number             VARCHAR(30)  NOT NULL,
  lease_type               VARCHAR(20)  NOT NULL,
  start_date               DATE         NOT NULL,
  end_date                 DATE,
  notice_period_months     INTEGER      NOT NULL DEFAULT 3,
  termination_received_on  DATE,
  terminated_by            VARCHAR(20),
  draft                    BOOLEAN      NOT NULL DEFAULT TRUE,
  anonymized_on            DATE,
  created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by               VARCHAR(100),
  modified_at              TIMESTAMPTZ,
  modified_by              VARCHAR(100),
  version                  BIGINT       NOT NULL DEFAULT 0,
  CONSTRAINT uq_lease_lease_number UNIQUE (lease_number),
  CONSTRAINT ck_lease_type CHECK (lease_type IN ('RESIDENTIAL', 'GARAGE_PARKING')),
  CONSTRAINT ck_lease_period CHECK (end_date IS NULL OR end_date >= start_date),
  CONSTRAINT ck_lease_notice_period CHECK (notice_period_months >= 0),
  CONSTRAINT ck_lease_terminated_by CHECK (terminated_by IS NULL OR terminated_by IN ('TENANT', 'LANDLORD'))
);

CREATE TABLE lease_party
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id     BIGINT       NOT NULL REFERENCES lease (id),
  person_id    BIGINT       NOT NULL REFERENCES person (id),
  party_role   VARCHAR(20)  NOT NULL,
  valid_from   DATE         NOT NULL,
  valid_to     DATE,
  created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT       NOT NULL DEFAULT 0,
  CONSTRAINT ck_lease_party_role CHECK (party_role IN ('MAIN_TENANT', 'CO_TENANT')),
  CONSTRAINT ck_lease_party_period CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
CREATE INDEX ix_lease_party_lease ON lease_party (lease_id);
CREATE INDEX ix_lease_party_person ON lease_party (person_id);

CREATE TABLE lease_unit
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id        BIGINT        NOT NULL REFERENCES lease (id),
  rental_unit_id  BIGINT        NOT NULL REFERENCES rental_unit (id),
  share           NUMERIC(5, 4) NOT NULL DEFAULT 1,
  valid_from      DATE          NOT NULL,
  valid_to        DATE,
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT ck_lease_unit_share CHECK (share > 0 AND share <= 1),
  CONSTRAINT ck_lease_unit_period CHECK (valid_to IS NULL OR valid_to >= valid_from),
  -- F-16 / BR-03: the full check (sum of shares <= 1 per unit and day) runs in OccupancyService.
  -- This safety net rejects overlapping full-share occupancies of the same unit. The spec names apartments;
  -- the constraint covers every unit type, because two overlapping share-1 rows always exceed 1.
  -- Deferrable so a service can end one occupancy and start the next in the same transaction.
  CONSTRAINT ex_lease_unit_full_share_overlap EXCLUDE USING gist (
    rental_unit_id WITH =,
    daterange(valid_from, valid_to, '[]') WITH &&
  ) WHERE (share = 1) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX ix_lease_unit_lease ON lease_unit (lease_id);
CREATE INDEX ix_lease_unit_rental_unit ON lease_unit (rental_unit_id);

CREATE TABLE condition_period
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id        BIGINT        NOT NULL REFERENCES lease (id),
  valid_from      DATE          NOT NULL,
  valid_to        DATE,
  household_size  INTEGER       NOT NULL,
  change_reason   VARCHAR(30)   NOT NULL,
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT ck_condition_period_period CHECK (valid_to IS NULL OR valid_to >= valid_from),
  CONSTRAINT ck_condition_period_household_size CHECK (household_size >= 0),
  -- BR-04: condition periods of one lease must not overlap. Deferrable because F-11 closes the previous
  -- period (valid_to = new valid_from - 1) in the same transaction that inserts the new one.
  CONSTRAINT ex_condition_period_overlap EXCLUDE USING gist (
    lease_id WITH =,
    daterange(valid_from, valid_to, '[]') WITH &&
  ) DEFERRABLE INITIALLY DEFERRED
);
CREATE INDEX ix_condition_period_lease ON condition_period (lease_id);

CREATE TABLE rent_component
(
  id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  condition_period_id  BIGINT         NOT NULL REFERENCES condition_period (id),
  -- Optional reference to a lease unit, e.g. additional rent for a garage (2.3.1).
  lease_unit_id        BIGINT         REFERENCES lease_unit (id),
  component_type       VARCHAR(30)    NOT NULL,
  monthly_amount       NUMERIC(14, 2) NOT NULL,
  created_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by           VARCHAR(100),
  modified_at          TIMESTAMPTZ,
  modified_by          VARCHAR(100),
  version              BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_rent_component_type CHECK (component_type IN
    ('BASE_RENT', 'ADDITIONAL_RENT', 'PREPAYMENT_OPERATING', 'PREPAYMENT_HEATING', 'PREPAYMENT_UTILITIES')),
  CONSTRAINT ck_rent_component_amount CHECK (monthly_amount >= 0),
  CONSTRAINT uq_rent_component UNIQUE NULLS NOT DISTINCT (condition_period_id, component_type, lease_unit_id)
);
CREATE INDEX ix_rent_component_condition_period ON rent_component (condition_period_id);

CREATE TABLE deposit
(
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  lease_id       BIGINT         NOT NULL REFERENCES lease (id),
  deposit_type   VARCHAR(20)    NOT NULL,
  amount         NUMERIC(14, 2) NOT NULL,
  refund_date    DATE,
  refund_amount  NUMERIC(14, 2),
  offset_note    VARCHAR(1000),
  created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by     VARCHAR(100),
  modified_at    TIMESTAMPTZ,
  modified_by    VARCHAR(100),
  version        BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_deposit_type CHECK (deposit_type IN ('CASH', 'DEPOSIT_ACCOUNT', 'GUARANTEE')),
  CONSTRAINT ck_deposit_amount CHECK (amount >= 0),
  CONSTRAINT ck_deposit_refund_amount CHECK (refund_amount IS NULL OR refund_amount >= 0)
);
CREATE INDEX ix_deposit_lease ON deposit (lease_id);

-- F-14: deposit payments, also in instalments.
CREATE TABLE deposit_payment
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  deposit_id   BIGINT         NOT NULL REFERENCES deposit (id),
  received_on  DATE           NOT NULL,
  amount       NUMERIC(14, 2) NOT NULL,
  created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by   VARCHAR(100),
  modified_at  TIMESTAMPTZ,
  modified_by  VARCHAR(100),
  version      BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_deposit_payment_amount CHECK (amount > 0)
);
CREATE INDEX ix_deposit_payment_deposit ON deposit_payment (deposit_id);

-- Envers audit tables (F-81).
CREATE TABLE lease_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_number VARCHAR(30), lease_type VARCHAR(20), start_date DATE, end_date DATE, notice_period_months INTEGER,
  termination_received_on DATE, terminated_by VARCHAR(20), draft BOOLEAN, anonymized_on DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE lease_party_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, person_id BIGINT, party_role VARCHAR(20), valid_from DATE, valid_to DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE lease_unit_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, rental_unit_id BIGINT, share NUMERIC(5, 4), valid_from DATE, valid_to DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE condition_period_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, valid_from DATE, valid_to DATE, household_size INTEGER, change_reason VARCHAR(30),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE rent_component_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  condition_period_id BIGINT, lease_unit_id BIGINT, component_type VARCHAR(30), monthly_amount NUMERIC(14, 2),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE deposit_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  lease_id BIGINT, deposit_type VARCHAR(20), amount NUMERIC(14, 2), refund_date DATE, refund_amount NUMERIC(14, 2),
  offset_note VARCHAR(1000),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE deposit_payment_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  deposit_id BIGINT, received_on DATE, amount NUMERIC(14, 2),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

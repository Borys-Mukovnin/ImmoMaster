-- Module: masterdata
-- Baseline schema from spec 2.3 (ER model part 1, entity table 2.3.2): property, rental unit, unit block, person.
-- Every table carries created_at/by, modified_at/by and version (2.3: "Alle Tabellen besitzen zusätzlich ...").
-- Entity conventions: @GeneratedValue(strategy = IDENTITY); created_at/modified_at map to Instant/OffsetDateTime.
-- IBAN columns hold AES-256-GCM ciphertext (AttributeConverter in common), hence TEXT.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE property
(
  id                          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name                        VARCHAR(200)  NOT NULL,
  street                      VARCHAR(200)  NOT NULL,
  house_number                VARCHAR(20)   NOT NULL,
  postal_code                 VARCHAR(10)   NOT NULL,
  city                        VARCHAR(100)  NOT NULL,
  landlord                    VARCHAR(300),
  sender                      VARCHAR(500),
  signatory                   VARCHAR(200),
  bank_account_iban           TEXT,
  bank_account_bic            VARCHAR(11),
  bank_name                   VARCHAR(200),
  heating_type                VARCHAR(100),
  fuel_type                   VARCHAR(100),
  -- E-06 / BR-07: consumption share of heating costs in percent, default 70.
  heating_consumption_share   NUMERIC(5, 2) NOT NULL DEFAULT 70,
  -- E-06: AGT (default) or NHN. Stored as the allocation key code; no FK because costs is a higher module.
  base_cost_allocation_key    VARCHAR(10)   NOT NULL DEFAULT 'AGT',
  active                      BOOLEAN       NOT NULL DEFAULT TRUE,
  created_at                  TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by                  VARCHAR(100),
  modified_at                 TIMESTAMPTZ,
  modified_by                 VARCHAR(100),
  version                     BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT ck_property_heating_consumption_share CHECK (heating_consumption_share BETWEEN 50 AND 70),
  CONSTRAINT ck_property_base_cost_allocation_key CHECK (base_cost_allocation_key IN ('AGT', 'NHN'))
);

CREATE TABLE rental_unit
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id     BIGINT        NOT NULL REFERENCES property (id),
  code            VARCHAR(30)   NOT NULL,
  unit_type       VARCHAR(20)   NOT NULL,
  location        VARCHAR(200),
  living_area     NUMERIC(10, 2),
  meter_numbers   VARCHAR(500),
  rentable_from   DATE,
  rentable_until  DATE,
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_rental_unit_property_code UNIQUE (property_id, code),
  CONSTRAINT ck_rental_unit_type CHECK (unit_type IN ('APARTMENT', 'GARAGE', 'PARKING_SPACE', 'STORAGE', 'OTHER')),
  -- F-02: living area is required for apartments.
  CONSTRAINT ck_rental_unit_living_area CHECK (
    (unit_type <> 'APARTMENT' OR living_area IS NOT NULL) AND (living_area IS NULL OR living_area > 0)),
  CONSTRAINT ck_rental_unit_rentable CHECK (rentable_until IS NULL OR rentable_from IS NULL OR rentable_until >= rentable_from)
);
CREATE INDEX ix_rental_unit_property ON rental_unit (property_id);

CREATE TABLE unit_block
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  rental_unit_id  BIGINT        NOT NULL REFERENCES rental_unit (id),
  valid_from      DATE          NOT NULL,
  valid_to        DATE,
  reason          VARCHAR(500)  NOT NULL,
  created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT ck_unit_block_period CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
CREATE INDEX ix_unit_block_rental_unit ON unit_block (rental_unit_id);

CREATE TABLE person
(
  id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  salutation            VARCHAR(30),
  title                 VARCHAR(50),
  first_name            VARCHAR(100),
  -- NOT NULL: anonymization (F-82) overwrites with a placeholder instead of NULL.
  last_name             VARCHAR(200)  NOT NULL,
  birth_date            DATE,
  phone                 VARCHAR(50),
  mobile                VARCHAR(50),
  email                 VARCHAR(254),
  street                VARCHAR(200),
  house_number          VARCHAR(20),
  postal_code           VARCHAR(10),
  city                  VARCHAR(100),
  iban                  TEXT,
  bic                   VARCHAR(11),
  direct_debit_mandate  BOOLEAN       NOT NULL DEFAULT FALSE,
  -- E-12: no ID card number, only "identity verified on/by".
  identity_verified_on  DATE,
  identity_verified_by  VARCHAR(100),
  anonymized_on         DATE,
  created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by            VARCHAR(100),
  modified_at           TIMESTAMPTZ,
  modified_by           VARCHAR(100),
  version               BIGINT        NOT NULL DEFAULT 0
);
CREATE INDEX ix_person_last_name ON person (last_name);

-- Envers audit tables (F-81). Version is not audited (Envers default).
CREATE TABLE property_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  name VARCHAR(200), street VARCHAR(200), house_number VARCHAR(20), postal_code VARCHAR(10), city VARCHAR(100),
  landlord VARCHAR(300), sender VARCHAR(500), signatory VARCHAR(200), bank_account_iban TEXT,
  bank_account_bic VARCHAR(11), bank_name VARCHAR(200), heating_type VARCHAR(100), fuel_type VARCHAR(100),
  heating_consumption_share NUMERIC(5, 2), base_cost_allocation_key VARCHAR(10), active BOOLEAN,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE rental_unit_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, code VARCHAR(30), unit_type VARCHAR(20), location VARCHAR(200), living_area NUMERIC(10, 2),
  meter_numbers VARCHAR(500), rentable_from DATE, rentable_until DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE unit_block_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  rental_unit_id BIGINT, valid_from DATE, valid_to DATE, reason VARCHAR(500),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE person_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  salutation VARCHAR(30), title VARCHAR(50), first_name VARCHAR(100), last_name VARCHAR(200), birth_date DATE,
  phone VARCHAR(50), mobile VARCHAR(50), email VARCHAR(254), street VARCHAR(200), house_number VARCHAR(20),
  postal_code VARCHAR(10), city VARCHAR(100), iban TEXT, bic VARCHAR(11), direct_debit_mandate BOOLEAN,
  identity_verified_on DATE, identity_verified_by VARCHAR(100), anonymized_on DATE,
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

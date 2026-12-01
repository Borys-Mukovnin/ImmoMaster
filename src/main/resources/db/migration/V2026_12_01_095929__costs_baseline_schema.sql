-- Module: costs
-- Baseline schema from spec 2.3 (ER model part 2, entity table 2.3.2).
-- Deviation from the ER figure: cost_item and consumption_reading reference (property_id, year) instead of
-- settlement_period, because costs sits below settlement in the module layers (overview.md §2) and its
-- migration runs first. The glossary already defines cost items "per property and settlement year".
-- CO2 data lives in co2_cost (table ownership in modules.md) instead of settlement_period.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- BetrKV § 2 catalog (seeded separately).
CREATE TABLE cost_type
(
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  betrkv_number  SMALLINT      NOT NULL,
  name           VARCHAR(200)  NOT NULL,
  allocatable    BOOLEAN       NOT NULL DEFAULT TRUE,
  heating        BOOLEAN       NOT NULL DEFAULT FALSE,
  created_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by     VARCHAR(100),
  modified_at    TIMESTAMPTZ,
  modified_by    VARCHAR(100),
  version        BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_cost_type_betrkv_number UNIQUE (betrkv_number),
  CONSTRAINT ck_cost_type_betrkv_number CHECK (betrkv_number BETWEEN 1 AND 17)
);

CREATE TABLE allocation_key
(
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code               VARCHAR(10)   NOT NULL,
  name               VARCHAR(200)  NOT NULL,
  allocation_method  VARCHAR(10)   NOT NULL,
  description        VARCHAR(1000),
  created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by         VARCHAR(100),
  modified_at        TIMESTAMPTZ,
  modified_by        VARCHAR(100),
  version            BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_allocation_key_code UNIQUE (code),
  -- 2.3.2: new keys need no code change as long as they use an existing method.
  CONSTRAINT ck_allocation_key_method CHECK (allocation_method IN ('NHN', 'MSE', 'PNZ', 'AWE', 'AGT', 'WVZ', 'FEST'))
);

CREATE TABLE cost_item
(
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id        BIGINT         NOT NULL REFERENCES property (id),
  year               SMALLINT       NOT NULL,
  cost_type_id       BIGINT         NOT NULL REFERENCES cost_type (id),
  allocation_key_id  BIGINT         NOT NULL REFERENCES allocation_key (id),
  name               VARCHAR(200)   NOT NULL,
  cost_group         VARCHAR(100),
  contractor         VARCHAR(200),
  reference          VARCHAR(100),
  allocation_factor  NUMERIC(12, 6) NOT NULL DEFAULT 1.0,
  created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by         VARCHAR(100),
  modified_at        TIMESTAMPTZ,
  modified_by        VARCHAR(100),
  version            BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_cost_item_year CHECK (year BETWEEN 2000 AND 2100),
  CONSTRAINT ck_cost_item_allocation_factor CHECK (allocation_factor > 0)
);
CREATE INDEX ix_cost_item_property_year ON cost_item (property_id, year);

CREATE TABLE invoice
(
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  cost_item_id    BIGINT         NOT NULL REFERENCES cost_item (id),
  invoice_date    DATE           NOT NULL,
  invoice_number  VARCHAR(100),
  service_from    DATE           NOT NULL,
  service_to      DATE           NOT NULL,
  -- Credit notes may be negative.
  amount          NUMERIC(14, 2) NOT NULL,
  file_path       VARCHAR(500),
  created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by      VARCHAR(100),
  modified_at     TIMESTAMPTZ,
  modified_by     VARCHAR(100),
  version         BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_invoice_service_period CHECK (service_to >= service_from)
);
CREATE INDEX ix_invoice_cost_item ON invoice (cost_item_id);

CREATE TABLE fuel_delivery
(
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id    BIGINT         NOT NULL REFERENCES property (id),
  delivery_date  DATE           NOT NULL,
  supplier       VARCHAR(200),
  quantity       NUMERIC(14, 3) NOT NULL,
  unit           VARCHAR(20)    NOT NULL,
  amount         NUMERIC(14, 2) NOT NULL,
  created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by     VARCHAR(100),
  modified_at    TIMESTAMPTZ,
  modified_by    VARCHAR(100),
  version        BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_fuel_delivery_quantity CHECK (quantity > 0),
  CONSTRAINT ck_fuel_delivery_amount CHECK (amount >= 0)
);
CREATE INDEX ix_fuel_delivery_property_date ON fuel_delivery (property_id, delivery_date);

-- Stock readings at a reference date (opening/closing stock, R-08). Value of the opening stock is needed for FIFO.
CREATE TABLE fuel_stock_reading
(
  id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id           BIGINT         NOT NULL REFERENCES property (id),
  reading_date          DATE           NOT NULL,
  quantity              NUMERIC(14, 3) NOT NULL,
  stock_value           NUMERIC(14, 2),
  capacity              NUMERIC(14, 3),
  determination_method  VARCHAR(30),
  created_at            TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by            VARCHAR(100),
  modified_at           TIMESTAMPTZ,
  modified_by           VARCHAR(100),
  version               BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT uq_fuel_stock_reading UNIQUE (property_id, reading_date),
  CONSTRAINT ck_fuel_stock_reading_quantity CHECK (quantity >= 0)
);

-- R-09 / E-07: CO2 costs per property and year.
CREATE TABLE co2_cost
(
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id   BIGINT         NOT NULL REFERENCES property (id),
  year          SMALLINT       NOT NULL,
  amount        NUMERIC(14, 2) NOT NULL,
  emissions_kg  NUMERIC(14, 3) NOT NULL,
  created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by    VARCHAR(100),
  modified_at   TIMESTAMPTZ,
  modified_by   VARCHAR(100),
  version       BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT uq_co2_cost_property_year UNIQUE (property_id, year),
  CONSTRAINT ck_co2_cost_amount CHECK (amount >= 0),
  CONSTRAINT ck_co2_cost_emissions CHECK (emissions_kg >= 0)
);

-- F-36: WVZ consumption value per year and lease unit, or per vacant rental unit (lease_unit_id NULL).
CREATE TABLE consumption_reading
(
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id        BIGINT         NOT NULL REFERENCES property (id),
  year               SMALLINT       NOT NULL,
  allocation_key_id  BIGINT         NOT NULL REFERENCES allocation_key (id),
  rental_unit_id     BIGINT         NOT NULL REFERENCES rental_unit (id),
  lease_unit_id      BIGINT         REFERENCES lease_unit (id),
  reading_value      NUMERIC(24, 10) NOT NULL,
  source             VARCHAR(30)    NOT NULL DEFAULT 'MANUAL',
  created_at         TIMESTAMPTZ    NOT NULL DEFAULT now(),
  created_by         VARCHAR(100),
  modified_at        TIMESTAMPTZ,
  modified_by        VARCHAR(100),
  version            BIGINT         NOT NULL DEFAULT 0,
  CONSTRAINT ck_consumption_reading_value CHECK (reading_value >= 0),
  CONSTRAINT uq_consumption_reading UNIQUE NULLS NOT DISTINCT (year, allocation_key_id, rental_unit_id, lease_unit_id)
);
CREATE INDEX ix_consumption_reading_property_year ON consumption_reading (property_id, year);

-- F-37: system-wide degree-day table, 12 per-mille values per validity year.
-- The rule "sum = 1000 per year" spans rows and is checked in the service.
CREATE TABLE degree_day_factor
(
  id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  valid_from_year  SMALLINT      NOT NULL,
  month            SMALLINT      NOT NULL,
  per_mille        NUMERIC(8, 3) NOT NULL,
  created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
  created_by       VARCHAR(100),
  modified_at      TIMESTAMPTZ,
  modified_by      VARCHAR(100),
  version          BIGINT        NOT NULL DEFAULT 0,
  CONSTRAINT uq_degree_day_factor UNIQUE (valid_from_year, month),
  CONSTRAINT ck_degree_day_factor_month CHECK (month BETWEEN 1 AND 12),
  CONSTRAINT ck_degree_day_factor_per_mille CHECK (per_mille >= 0 AND per_mille <= 1000)
);

-- Envers audit tables for the financial entities (F-81).
CREATE TABLE cost_item_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, year SMALLINT, cost_type_id BIGINT, allocation_key_id BIGINT, name VARCHAR(200),
  cost_group VARCHAR(100), contractor VARCHAR(200), reference VARCHAR(100), allocation_factor NUMERIC(12, 6),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE invoice_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  cost_item_id BIGINT, invoice_date DATE, invoice_number VARCHAR(100), service_from DATE, service_to DATE,
  amount NUMERIC(14, 2), file_path VARCHAR(500),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE fuel_delivery_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, delivery_date DATE, supplier VARCHAR(200), quantity NUMERIC(14, 3), unit VARCHAR(20),
  amount NUMERIC(14, 2),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE fuel_stock_reading_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, reading_date DATE, quantity NUMERIC(14, 3), stock_value NUMERIC(14, 2),
  capacity NUMERIC(14, 3), determination_method VARCHAR(30),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE co2_cost_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, year SMALLINT, amount NUMERIC(14, 2), emissions_kg NUMERIC(14, 3),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

-- Consumption values and degree days drive the heating cost split, so their history is audited too.
CREATE TABLE consumption_reading_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, year SMALLINT, allocation_key_id BIGINT, rental_unit_id BIGINT, lease_unit_id BIGINT,
  reading_value NUMERIC(24, 10), source VARCHAR(30),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE degree_day_factor_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  valid_from_year SMALLINT, month SMALLINT, per_mille NUMERIC(8, 3),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

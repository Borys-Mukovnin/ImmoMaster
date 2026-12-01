-- Module: settlement
-- Baseline schema from spec 2.3 (ER model part 2, entity table 2.3.2, status model 2.3.3).
-- party_settlement and settlement_line hold values frozen at release; they are immutable after release
-- (enforced in the service). Intermediate engine values use NUMERIC(24,10), booked/printed totals NUMERIC(14,2).
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

CREATE TABLE settlement_period
(
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  property_id   BIGINT       NOT NULL REFERENCES property (id),
  year          SMALLINT     NOT NULL,
  period_start  DATE         NOT NULL,
  period_end    DATE         NOT NULL,
  status        VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
  released_at   TIMESTAMPTZ,
  released_by   VARCHAR(100),
  created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
  created_by    VARCHAR(100),
  modified_at   TIMESTAMPTZ,
  modified_by   VARCHAR(100),
  version       BIGINT       NOT NULL DEFAULT 0,
  CONSTRAINT uq_settlement_period_property_year UNIQUE (property_id, year),
  CONSTRAINT ck_settlement_period_status CHECK (status IN ('OPEN', 'CALCULATED', 'RELEASED', 'CLOSED')),
  CONSTRAINT ck_settlement_period_range CHECK (period_end >= period_start),
  CONSTRAINT ck_settlement_period_released CHECK (status IN ('OPEN', 'CALCULATED') OR released_at IS NOT NULL)
);

CREATE TABLE party_settlement
(
  id                    BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  settlement_period_id  BIGINT          NOT NULL REFERENCES settlement_period (id),
  lease_id              BIGINT          NOT NULL REFERENCES lease (id),
  usage_from            DATE            NOT NULL,
  usage_to              DATE            NOT NULL,
  usage_days            INTEGER         NOT NULL,
  cost_share            NUMERIC(14, 2)  NOT NULL,
  prepayment_paid       NUMERIC(14, 2)  NOT NULL,
  prepayment_due        NUMERIC(14, 2)  NOT NULL,
  -- R-11: balance = prepayment_paid - cost_share (> 0 credit, < 0 amount due).
  balance               NUMERIC(14, 2)  NOT NULL,
  pdf_path              VARCHAR(500),
  created_at            TIMESTAMPTZ     NOT NULL DEFAULT now(),
  created_by            VARCHAR(100),
  modified_at           TIMESTAMPTZ,
  modified_by           VARCHAR(100),
  version               BIGINT          NOT NULL DEFAULT 0,
  CONSTRAINT uq_party_settlement UNIQUE (settlement_period_id, lease_id),
  CONSTRAINT ck_party_settlement_usage CHECK (usage_to >= usage_from AND usage_days > 0)
);
CREATE INDEX ix_party_settlement_lease ON party_settlement (lease_id);

CREATE TABLE settlement_line
(
  id                   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  party_settlement_id  BIGINT          NOT NULL REFERENCES party_settlement (id),
  cost_item_id         BIGINT          NOT NULL REFERENCES cost_item (id),
  party_units          NUMERIC(24, 10) NOT NULL,
  total_units          NUMERIC(24, 10) NOT NULL,
  -- Unrounded share (R-14: round only on output/booking).
  share_amount         NUMERIC(24, 10) NOT NULL,
  created_at           TIMESTAMPTZ     NOT NULL DEFAULT now(),
  created_by           VARCHAR(100),
  modified_at          TIMESTAMPTZ,
  modified_by          VARCHAR(100),
  version              BIGINT          NOT NULL DEFAULT 0,
  CONSTRAINT uq_settlement_line UNIQUE (party_settlement_id, cost_item_id)
);
CREATE INDEX ix_settlement_line_cost_item ON settlement_line (cost_item_id);

-- Envers audit tables (F-81).
CREATE TABLE settlement_period_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  property_id BIGINT, year SMALLINT, period_start DATE, period_end DATE, status VARCHAR(20),
  released_at TIMESTAMPTZ, released_by VARCHAR(100),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE party_settlement_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  settlement_period_id BIGINT, lease_id BIGINT, usage_from DATE, usage_to DATE, usage_days INTEGER,
  cost_share NUMERIC(14, 2), prepayment_paid NUMERIC(14, 2), prepayment_due NUMERIC(14, 2), balance NUMERIC(14, 2),
  pdf_path VARCHAR(500),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

CREATE TABLE settlement_line_aud
(
  id BIGINT NOT NULL, rev INTEGER NOT NULL REFERENCES revinfo (rev), revtype SMALLINT,
  party_settlement_id BIGINT, cost_item_id BIGINT, party_units NUMERIC(24, 10), total_units NUMERIC(24, 10),
  share_amount NUMERIC(24, 10),
  created_at TIMESTAMPTZ, created_by VARCHAR(100), modified_at TIMESTAMPTZ, modified_by VARCHAR(100),
  PRIMARY KEY (id, rev)
);

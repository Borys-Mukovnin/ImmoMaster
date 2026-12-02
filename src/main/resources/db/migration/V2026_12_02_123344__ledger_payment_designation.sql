-- Module: ledger
-- payment designation
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

-- F-22, E-03, UC-07 step 4: the tenant's payment designation (Zahlungsbestimmung, § 366 Abs. 1 BGB),
-- e.g. "base rent only". NULL = no designation, allocation follows the E-03 order.
ALTER TABLE payment
  ADD COLUMN designation VARCHAR(30),
  ADD CONSTRAINT ck_payment_designation CHECK (designation IS NULL OR designation IN
    ('BASE_RENT', 'ADDITIONAL_RENT', 'PREPAYMENT_OPERATING', 'PREPAYMENT_HEATING', 'PREPAYMENT_UTILITIES',
     'SETTLEMENT_BALANCE'));

ALTER TABLE payment_aud ADD COLUMN designation VARCHAR(30);

-- Settlement letters (F-45, T-13, T-14, T-29). Released periods with stored results; cost data, property
-- details (encrypted IBAN) come from mocks in the test. Fixed IDs 99xx; rolled back.
--   9901 "Fachinformatikerstraße 31", 2025 released (No. 1):
--     9931 Herr Mieter4 on EG_R (79 m²) all year: share 2,411.12 €, paid 2,760.00 €, credit 348.88 € (T-13)
--     9932 Herr Mieter15 on EG_L from 01.08.2025 (153 days): 696.95 €, 900.00 €, credit 203.05 € (T-13)
--     9933 Frau Mieter10 on OG1_L all year: 1,000.00 €, 900.00 €, amount due 100.00 € (T-14, synthetic)
--   9902 "Schaltjahrhaus", 2028 released: 9934 Herr Mieter20 on S1 all year, 366 days (T-29)
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9901, 'Fachinformatikerstraße 31', 'Fachinformatikerstraße', '31', '42651', 'Solingen'),
       (9902, 'Schaltjahrhaus', 'Teststraße', '99', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (9911, 9901, 'EG_R', 'APARTMENT', 79),
       (9912, 9901, 'EG_L', 'APARTMENT', 60),
       (9913, 9901, 'OG1_L', 'APARTMENT', 50),
       (9914, 9902, 'S1', 'APARTMENT', 70);
INSERT INTO person (id, salutation, first_name, last_name, street, house_number, postal_code, city)
OVERRIDING SYSTEM VALUE
VALUES (9921, 'Herr', 'Max', 'Mieter4', 'Fachinformatikerstraße', '31', '42651', 'Solingen'),
       (9922, 'Herr', 'Moritz', 'Mieter15', 'Fachinformatikerstraße', '31', '42651', 'Solingen'),
       (9923, 'Frau', 'Mia', 'Mieter10', 'Fachinformatikerstraße', '31', '42651', 'Solingen'),
       (9924, 'Herr', 'Leo', 'Mieter20', 'Teststraße', '99', '42651', 'Solingen');
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (9931, 'V-2024-004', 'RESIDENTIAL', '2024-01-01', NULL, FALSE),
       (9932, 'V-2025-015', 'RESIDENTIAL', '2025-08-01', NULL, FALSE),
       (9933, 'V-2024-010', 'RESIDENTIAL', '2024-01-01', NULL, FALSE),
       (9934, 'V-2028-020', 'RESIDENTIAL', '2028-01-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES
  (9931, 9911, 1, '2024-01-01'),
  (9932, 9912, 1, '2025-08-01'),
  (9933, 9913, 1, '2024-01-01'),
  (9934, 9914, 1, '2028-01-01');
INSERT INTO lease_party (lease_id, person_id, party_role, valid_from) VALUES
  (9931, 9921, 'MAIN_TENANT', '2024-01-01'),
  (9932, 9922, 'MAIN_TENANT', '2025-08-01'),
  (9933, 9923, 'MAIN_TENANT', '2024-01-01'),
  (9934, 9924, 'MAIN_TENANT', '2028-01-01');
-- 17 cost items 9951..9967, one per § 2 BetrKV number; names and amounts come from the mocked CostService.
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name) OVERRIDING SYSTEM VALUE
SELECT 9950 + n, 9901, 2025, (SELECT id FROM cost_type WHERE betrkv_number = n),
       (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Position ' || n
FROM generate_series(1, 17) AS n;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name) OVERRIDING SYSTEM VALUE
VALUES (9968, 9902, 2028, (SELECT id FROM cost_type WHERE betrkv_number = 1),
        (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Grundsteuer');
INSERT INTO settlement_period (id, property_id, year, period_start, period_end, status, released_at, released_by,
                               release_number) OVERRIDING SYSTEM VALUE
VALUES (9981, 9901, 2025, '2025-01-01', '2025-12-31', 'RELEASED', '2026-03-02 09:00:00+01', 'sb1', 1),
       (9982, 9902, 2028, '2028-01-01', '2028-12-31', 'RELEASED', '2029-03-01 09:00:00+01', 'sb1', 1);
INSERT INTO party_settlement (id, settlement_period_id, lease_id, usage_from, usage_to, usage_days, cost_share,
                              prepayment_paid, prepayment_due, balance) OVERRIDING SYSTEM VALUE
VALUES (9971, 9981, 9931, '2025-01-01', '2025-12-31', 365, 2411.12, 2760.00, 2760.00, 348.88),
       (9972, 9981, 9932, '2025-08-01', '2025-12-31', 153, 696.95, 900.00, 900.00, 203.05),
       (9973, 9981, 9933, '2025-01-01', '2025-12-31', 365, 1000.00, 900.00, 900.00, -100.00),
       (9974, 9982, 9934, '2028-01-01', '2028-12-31', 366, 500.00, 600.00, 600.00, 100.00);
-- Mieter4: 17 cost item lines plus heating and CO2 parts; together 2,411.12 € (values synthetic but consistent).
INSERT INTO settlement_line (party_settlement_id, cost_item_id, line_kind, key_code, party_units, total_units,
                             share_amount)
SELECT 9971, 9950 + n, 'COST_ITEM', CASE WHEN n = 2 THEN 'MSE' ELSE 'NHN' END, 28835, 120450, 100 + n
FROM generate_series(1, 17) AS n;
INSERT INTO settlement_line (party_settlement_id, cost_item_id, line_kind, key_code, party_units, total_units,
                             share_amount) VALUES
  (9971, NULL, 'HEATING_BASE', 'NHN', 28835, 120450, 193.06),
  (9971, NULL, 'HEATING_CONSUMPTION', 'WVZ', 4200, 18000, 350.48),
  (9971, NULL, 'CO2_BASE', 'NHN', 28835, 120450, 3.14),
  (9971, NULL, 'CO2_CONSUMPTION', 'WVZ', 4200, 18000, 11.44),
  (9972, 9951, 'COST_ITEM', 'NHN', 9180, 120450, 696.95),
  (9973, 9951, 'COST_ITEM', 'NHN', 18250, 120450, 1000.00),
  (9974, 9968, 'COST_ITEM', 'NHN', 25620, 25620, 500.00);

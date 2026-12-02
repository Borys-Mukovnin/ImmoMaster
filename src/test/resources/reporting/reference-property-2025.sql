-- Synthetic reference property for dashboard tests (F-60). Reproduces the totals of T-18 (31.12.2025),
-- the rent change of T-17 (Mieter12: 360 -> 385 base rent from 01.11.2025), the tenant change of T-01
-- (EG_L: Mietgemeinschaft13 until 31.07.2025, Mieter15 from 01.08.2025) and the yearly prepayments of T-10
-- (e.g. Mieter12: 200 x 10 + 175 x 2 = 2,350). Individual base rents are made up so that they add up to
-- 2,800; garages (2 x 40) and parking spaces (6 x 17.50) give the 185 additional rent.
-- Fixed IDs >= 9000 so the data can't clash with other test data.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9001, 'Fachinformatikerstraße 31', 'Fachinformatikerstraße', '31', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9101, 9001, 'EG_L', 'APARTMENT', 58), (9102, 9001, 'EG_R', 'APARTMENT', 79),
  (9103, 9001, 'OG1_L', 'APARTMENT', 62), (9104, 9001, 'OG1_R', 'APARTMENT', 79),
  (9105, 9001, 'OG2_L', 'APARTMENT', 50), (9106, 9001, 'OG2_R', 'APARTMENT', 59),
  (9111, 9001, 'SP1', 'PARKING_SPACE', NULL), (9112, 9001, 'SP2', 'PARKING_SPACE', NULL),
  (9113, 9001, 'SP3', 'PARKING_SPACE', NULL), (9114, 9001, 'SP4', 'PARKING_SPACE', NULL),
  (9115, 9001, 'SP5', 'PARKING_SPACE', NULL), (9116, 9001, 'SP6', 'PARKING_SPACE', NULL),
  (9121, 9001, 'G1', 'GARAGE', NULL), (9122, 9001, 'G2', 'GARAGE', NULL);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (9201, NULL, 'Mieter15'), (9202, NULL, 'Mieter4'), (9203, NULL, 'Mieter10'),
  (9204, 'Cécile', 'Mieter14a'), (9205, 'Damiano', 'Mieter14b'), (9206, NULL, 'Mieter12'),
  (9207, NULL, 'Mieter2a'), (9208, NULL, 'Mieter2b'), (9209, NULL, 'Mieter2c'),
  (9210, NULL, 'Mieter13a'), (9211, NULL, 'Mieter13b');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (9301, 'V-2025-014', 'RESIDENTIAL', '2025-08-01', NULL, FALSE),
  (9302, 'V-2019-002', 'RESIDENTIAL', '2019-01-01', NULL, FALSE),
  (9303, 'V-2021-005', 'RESIDENTIAL', '2021-01-01', NULL, FALSE),
  (9304, 'V-2022-008', 'RESIDENTIAL', '2022-01-01', NULL, FALSE),
  (9305, 'V-2018-003', 'RESIDENTIAL', '2018-01-01', NULL, FALSE),
  (9306, 'V-2017-001', 'RESIDENTIAL', '2017-01-01', NULL, FALSE),
  (9307, 'V-2020-010', 'RESIDENTIAL', '2020-01-01', '2025-07-31', FALSE);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from) VALUES
  (9301, 9201, 'MAIN_TENANT', '2025-08-01'), (9302, 9202, 'MAIN_TENANT', '2019-01-01'),
  (9303, 9203, 'MAIN_TENANT', '2021-01-01'), (9304, 9204, 'MAIN_TENANT', '2022-01-01'),
  (9304, 9205, 'CO_TENANT', '2022-01-01'), (9305, 9206, 'MAIN_TENANT', '2018-01-01'),
  (9306, 9207, 'MAIN_TENANT', '2017-01-01'), (9306, 9208, 'CO_TENANT', '2017-01-01'),
  (9306, 9209, 'CO_TENANT', '2017-01-01'), (9307, 9210, 'MAIN_TENANT', '2020-01-01'),
  (9307, 9211, 'CO_TENANT', '2020-01-01');

INSERT INTO lease_unit (lease_id, rental_unit_id, valid_from, valid_to) VALUES
  (9301, 9101, '2025-08-01', NULL), (9301, 9111, '2025-08-01', NULL),
  (9302, 9102, '2019-01-01', NULL), (9302, 9112, '2019-01-01', NULL), (9302, 9121, '2019-01-01', NULL),
  (9303, 9103, '2021-01-01', NULL), (9303, 9113, '2021-01-01', NULL),
  (9304, 9104, '2022-01-01', NULL), (9304, 9114, '2022-01-01', NULL), (9304, 9122, '2022-01-01', NULL),
  (9305, 9105, '2018-01-01', NULL), (9305, 9115, '2018-01-01', NULL),
  (9306, 9106, '2017-01-01', NULL), (9306, 9116, '2017-01-01', NULL),
  (9307, 9101, '2020-01-01', '2025-07-31'), (9307, 9111, '2020-01-01', '2025-07-31');

INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (9401, 9301, '2025-08-01', NULL, 1, 'NEW_LEASE'),
  (9402, 9302, '2019-01-01', NULL, 1, 'NEW_LEASE'),
  (9403, 9303, '2021-01-01', NULL, 1, 'NEW_LEASE'),
  (9404, 9304, '2022-01-01', NULL, 2, 'NEW_LEASE'),
  (9405, 9305, '2018-01-01', '2025-10-31', 1, 'NEW_LEASE'),
  (9406, 9305, '2025-11-01', NULL, 1, 'RENT_CHANGE'),
  (9407, 9306, '2017-01-01', NULL, 3, 'NEW_LEASE'),
  (9408, 9307, '2020-01-01', '2025-07-31', 2, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (9401, 'BASE_RENT', 420), (9401, 'ADDITIONAL_RENT', 17.50), (9401, 'PREPAYMENT_OPERATING', 120),
  (9401, 'PREPAYMENT_HEATING', 60),
  (9402, 'BASE_RENT', 570), (9402, 'ADDITIONAL_RENT', 57.50), (9402, 'PREPAYMENT_OPERATING', 150),
  (9402, 'PREPAYMENT_HEATING', 80),
  (9403, 'BASE_RENT', 450), (9403, 'ADDITIONAL_RENT', 17.50), (9403, 'PREPAYMENT_OPERATING', 100),
  (9403, 'PREPAYMENT_HEATING', 50),
  (9404, 'BASE_RENT', 560), (9404, 'ADDITIONAL_RENT', 57.50), (9404, 'PREPAYMENT_OPERATING', 140),
  (9404, 'PREPAYMENT_HEATING', 80),
  (9405, 'BASE_RENT', 360), (9405, 'ADDITIONAL_RENT', 17.50), (9405, 'PREPAYMENT_OPERATING', 130),
  (9405, 'PREPAYMENT_HEATING', 70),
  (9406, 'BASE_RENT', 385), (9406, 'ADDITIONAL_RENT', 17.50), (9406, 'PREPAYMENT_OPERATING', 110),
  (9406, 'PREPAYMENT_HEATING', 65),
  (9407, 'BASE_RENT', 415), (9407, 'ADDITIONAL_RENT', 17.50), (9407, 'PREPAYMENT_OPERATING', 140),
  (9407, 'PREPAYMENT_HEATING', 70), (9407, 'PREPAYMENT_UTILITIES', 10),
  (9408, 'BASE_RENT', 420), (9408, 'ADDITIONAL_RENT', 17.50), (9408, 'PREPAYMENT_OPERATING', 140),
  (9408, 'PREPAYMENT_HEATING', 70);

-- Second property for vacancy cases: one rented, one vacant and one blocked flat (all 50 m²), a flat that is
-- not rentable yet (excluded from the stock), a flat shared half/half, and a draft lease that must not count.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9002, 'Leerstandshaus', 'Teststraße', '2', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area, rentable_from) OVERRIDING SYSTEM VALUE
VALUES
  (9131, 9002, 'A', 'APARTMENT', 50, NULL), (9132, 9002, 'B', 'APARTMENT', 50, NULL),
  (9133, 9002, 'C', 'APARTMENT', 50, NULL), (9134, 9002, 'NEU', 'APARTMENT', 50, '2026-06-01'),
  (9135, 9002, 'WG', 'APARTMENT', 100, NULL);

INSERT INTO unit_block (rental_unit_id, valid_from, valid_to, reason) VALUES
  (9133, '2025-12-01', '2026-01-31', 'Renovierung');

INSERT INTO lease (id, lease_number, lease_type, start_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (9311, 'V-2024-100', 'RESIDENTIAL', '2024-01-01', FALSE),
  (9312, 'V-2025-101', 'RESIDENTIAL', '2025-01-01', FALSE),
  (9313, 'V-2025-102', 'RESIDENTIAL', '2025-01-01', FALSE),
  (9314, 'V-2025-103', 'RESIDENTIAL', '2025-12-01', TRUE);

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES
  (9311, 9131, 1, '2024-01-01'), (9312, 9135, 0.5, '2025-01-01'), (9313, 9135, 0.5, '2025-01-01'),
  (9314, 9132, 1, '2025-12-01');

INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (9411, 9311, '2024-01-01', 1, 'NEW_LEASE'), (9412, 9312, '2025-01-01', 1, 'NEW_LEASE'),
       (9413, 9313, '2025-01-01', 1, 'NEW_LEASE'), (9414, 9314, '2025-12-01', 1, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (9411, 'BASE_RENT', 400), (9412, 'BASE_RENT', 350), (9413, 'BASE_RENT', 350), (9414, 'BASE_RENT', 999);

-- Third property, deactivated (sold, F-01): one let flat. Counts only when chosen explicitly, never in "all".
INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE
VALUES (9003, 'Verkauftes Haus', 'Teststraße', '3', '42651', 'Solingen', FALSE);

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (9141, 9003, 'A', 'APARTMENT', 70);

INSERT INTO lease (id, lease_number, lease_type, start_date, draft) OVERRIDING SYSTEM VALUE
VALUES (9321, 'V-2023-200', 'RESIDENTIAL', '2023-01-01', FALSE);

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (9321, 9141, 1, '2023-01-01');

INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (9421, 9321, '2023-01-01', 1, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES (9421, 'BASE_RENT', 500);

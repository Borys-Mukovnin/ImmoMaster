-- ImmoMaster demo database. Synthetic data only; guide: demo/README.md.
-- Fills an EMPTY database after the application has started once (Flyway creates the tables). Load with psql -v ON_ERROR_STOP=1.
-- Property REF-31 carries the reference year 2025 (spec 7.3, src/test/resources/reference-2025/),
-- property DEMO-2 carries one test case per situation as of 08.12.2026.
BEGIN;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM property) OR EXISTS (SELECT 1 FROM person) OR EXISTS (SELECT 1 FROM lease) THEN
    RAISE EXCEPTION 'Demo-Daten nur in eine leere Datenbank laden (siehe demo/README.md).';
  END IF;
END $$;

-- ----------------------------------------------------------------------------------------------------
-- Degree-day table (per mille), used by the heating base costs
INSERT INTO degree_day_factor (valid_from_year, month, per_mille) VALUES
  (2020, 1, 170),
  (2020, 2, 150),
  (2020, 3, 130),
  (2020, 4, 80),
  (2020, 5, 40),
  (2020, 6, 14),
  (2020, 7, 13),
  (2020, 8, 13),
  (2020, 9, 30),
  (2020, 10, 80),
  (2020, 11, 120),
  (2020, 12, 160)
ON CONFLICT DO NOTHING;

-- ----------------------------------------------------------------------------------------------------
-- Properties
INSERT INTO property (id, code, name, street, house_number, postal_code, city, landlord, sender, signatory, fuel_type, heating_type, heating_consumption_share, base_cost_allocation_key) OVERRIDING SYSTEM VALUE VALUES
  (1, 'REF-31', 'Fachinformatikerstraße 31', 'Fachinformatikerstraße', '31', '42651', 'Solingen', 'Hausverwaltung Demo', 'Hausverwaltung Demo, Teststraße 1, 42651 Solingen', 'Demo Verwaltung', 'Holzpellets', 'Zentralheizung', 70, 'AGT'),
  (2, 'DEMO-2', 'Gartenweg 5', 'Gartenweg', '5', '42699', 'Solingen', 'Hausverwaltung Demo', 'Hausverwaltung Demo, Teststraße 1, 42651 Solingen', 'Demo Verwaltung', 'Erdgas', 'Zentralheizung', 70, 'NHN');

-- ----------------------------------------------------------------------------------------------------
-- Rental units (DG-L is vacant since 01.07.2026, ST1 is blocked)
INSERT INTO rental_unit (id, property_id, code, unit_type, location, living_area) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, 'EG_L', 'APARTMENT', NULL, 53.0),
  (2, 1, 'EG_R', 'APARTMENT', NULL, 79.0),
  (3, 1, 'OG1_L', 'APARTMENT', NULL, 53.0),
  (4, 1, 'OG1_R', 'APARTMENT', NULL, 79.0),
  (5, 1, 'OG2_L', 'APARTMENT', NULL, 50.0),
  (6, 1, 'OG2_R', 'APARTMENT', NULL, 73.0),
  (11, 1, 'Stellplatz 1', 'PARKING_SPACE', NULL, NULL),
  (12, 1, 'Stellplatz 2', 'PARKING_SPACE', NULL, NULL),
  (13, 1, 'Stellplatz 3', 'PARKING_SPACE', NULL, NULL),
  (14, 1, 'Stellplatz 4', 'PARKING_SPACE', NULL, NULL),
  (15, 1, 'Stellplatz 5', 'PARKING_SPACE', NULL, NULL),
  (16, 1, 'Stellplatz 6', 'PARKING_SPACE', NULL, NULL),
  (21, 1, 'Garage L', 'GARAGE', NULL, NULL),
  (22, 1, 'Garage R', 'GARAGE', NULL, NULL),
  (31, 1, 'Speicherraum', 'STORAGE', NULL, NULL),
  (101, 2, 'EG-L', 'APARTMENT', 'Erdgeschoss links', 55),
  (102, 2, 'EG-R', 'APARTMENT', 'Erdgeschoss rechts', 50),
  (103, 2, 'OG1-L', 'APARTMENT', '1. Obergeschoss links', 78),
  (104, 2, 'OG1-R', 'APARTMENT', '1. Obergeschoss rechts', 66),
  (105, 2, 'DG-L', 'APARTMENT', 'Dachgeschoss links', 48),
  (106, 2, 'DG-R', 'APARTMENT', 'Dachgeschoss rechts', 69),
  (107, 2, 'G1', 'GARAGE', 'Hof', NULL),
  (108, 2, 'ST1', 'PARKING_SPACE', 'Hof', NULL);
INSERT INTO unit_block (id, rental_unit_id, valid_from, valid_to, reason) OVERRIDING SYSTEM VALUE VALUES
  (1, 108, '2026-11-01', '2027-03-31', 'Pflaster wird erneuert');

-- ----------------------------------------------------------------------------------------------------
-- Persons
INSERT INTO person (id, person_number, salutation, first_name, last_name, birth_date, email, phone) OVERRIDING SYSTEM VALUE VALUES
  (1, 'P-1001', 'Frau', 'Test', 'Mieter15', NULL, 'person1@example.org', NULL),
  (2, 'P-1002', 'Herr', 'Test', 'Mieter13a', NULL, 'person2@example.org', NULL),
  (3, 'P-1003', 'Frau', 'Test', 'Mieter13b', NULL, 'person3@example.org', NULL),
  (4, 'P-1004', 'Herr', 'Test', 'Mieter4', NULL, 'person4@example.org', NULL),
  (5, 'P-1005', 'Frau', 'Test', 'Mieter10', NULL, 'person5@example.org', NULL),
  (6, 'P-1006', 'Frau', 'Cécile', 'Mieter14a', NULL, 'person6@example.org', NULL),
  (7, 'P-1007', 'Herr', 'Damiano', 'Mieter14b', NULL, 'person7@example.org', NULL),
  (8, 'P-1008', 'Herr', 'Test', 'Mieter12', NULL, 'person8@example.org', NULL),
  (9, 'P-1009', 'Frau', 'Test', 'Mieter2a', NULL, 'person9@example.org', NULL),
  (10, 'P-1010', 'Herr', 'Test', 'Mieter2b', NULL, 'person10@example.org', NULL),
  (101, 'P-2001', 'Frau', 'Anna', 'Pünktlich', '1988-03-14', 'person101@example.org', '+49 212 000000'),
  (102, 'P-2002', 'Herr', 'Ben', 'Teilzahler', '1995-11-02', 'person102@example.org', '+49 212 000000'),
  (103, 'P-2003', 'Frau', 'Carla', 'Rückstand', '1983-07-21', 'person103@example.org', '+49 212 000000'),
  (104, 'P-2004', 'Herr', 'Cem', 'Rückstand', '1981-01-09', 'person104@example.org', '+49 212 000000'),
  (105, 'P-2005', 'Frau', 'Dora', 'Kündigung', '1990-05-30', 'person105@example.org', '+49 212 000000'),
  (106, 'P-2006', 'Herr', 'Emil', 'Ausgezogen', '1976-12-12', 'person106@example.org', '+49 212 000000'),
  (107, 'P-2007', 'Frau', 'Fiona', 'Neueinzug', '1999-08-18', 'person107@example.org', '+49 212 000000'),
  (108, 'P-2008', 'Herr', 'Gregor', 'Entwurf', '1993-02-27', 'person108@example.org', '+49 212 000000'),
  (109, 'P-2009', 'Frau', 'Hilde', 'Altmieterin', '1960-04-04', 'person109@example.org', '+49 212 000000');

-- ----------------------------------------------------------------------------------------------------
-- Leases (V-D-107 is a draft, V-D-108 ended 2019: candidate of the deletion run)
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, termination_received_on, terminated_by, draft) OVERRIDING SYSTEM VALUE VALUES
  (1, 'V-REF-1', 'RESIDENTIAL', '2025-08-01', NULL, NULL, NULL, FALSE),
  (2, 'V-REF-2', 'RESIDENTIAL', '2023-05-15', '2025-07-31', NULL, NULL, FALSE),
  (3, 'V-REF-3', 'RESIDENTIAL', '2023-07-01', NULL, NULL, NULL, FALSE),
  (4, 'V-REF-4', 'RESIDENTIAL', '2020-11-01', NULL, NULL, NULL, FALSE),
  (5, 'V-REF-5', 'RESIDENTIAL', '2023-08-01', NULL, NULL, NULL, FALSE),
  (6, 'V-REF-6', 'RESIDENTIAL', '2022-04-01', NULL, NULL, NULL, FALSE),
  (7, 'V-REF-7', 'RESIDENTIAL', '2022-07-01', NULL, NULL, NULL, FALSE),
  (101, 'V-D-101', 'RESIDENTIAL', '2022-04-01', NULL, NULL, NULL, FALSE),
  (102, 'V-D-102', 'RESIDENTIAL', '2024-02-01', NULL, NULL, NULL, FALSE),
  (103, 'V-D-103', 'RESIDENTIAL', '2023-09-01', NULL, NULL, NULL, FALSE),
  (104, 'V-D-104', 'RESIDENTIAL', '2021-06-01', '2027-01-31', '2026-10-28', 'TENANT', FALSE),
  (105, 'V-D-105', 'RESIDENTIAL', '2023-01-01', '2026-06-30', '2026-03-20', 'TENANT', FALSE),
  (106, 'V-D-106', 'RESIDENTIAL', '2027-01-01', NULL, NULL, NULL, FALSE),
  (107, 'V-D-107', 'RESIDENTIAL', '2027-02-01', NULL, NULL, NULL, TRUE),
  (108, 'V-D-108', 'RESIDENTIAL', '2017-01-01', '2019-12-31', '2019-09-15', 'TENANT', FALSE);
INSERT INTO lease_party (id, lease_id, person_id, party_role, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, 1, 'MAIN_TENANT', '2025-08-01', NULL),
  (2, 2, 2, 'MAIN_TENANT', '2023-05-15', '2025-07-31'),
  (3, 2, 3, 'CO_TENANT', '2023-05-15', '2025-07-31'),
  (4, 3, 4, 'MAIN_TENANT', '2023-07-01', NULL),
  (5, 4, 5, 'MAIN_TENANT', '2020-11-01', NULL),
  (6, 5, 6, 'MAIN_TENANT', '2023-08-01', NULL),
  (7, 5, 7, 'CO_TENANT', '2023-08-01', NULL),
  (8, 6, 8, 'MAIN_TENANT', '2022-04-01', NULL),
  (9, 7, 9, 'MAIN_TENANT', '2022-07-01', NULL),
  (10, 7, 10, 'CO_TENANT', '2022-07-01', NULL),
  (101, 101, 101, 'MAIN_TENANT', '2022-04-01', NULL),
  (102, 102, 102, 'MAIN_TENANT', '2024-02-01', NULL),
  (103, 103, 103, 'MAIN_TENANT', '2023-09-01', NULL),
  (104, 103, 104, 'CO_TENANT', '2023-09-01', NULL),
  (105, 104, 105, 'MAIN_TENANT', '2021-06-01', '2027-01-31'),
  (106, 105, 106, 'MAIN_TENANT', '2023-01-01', '2026-06-30'),
  (107, 106, 107, 'MAIN_TENANT', '2027-01-01', NULL),
  (108, 107, 108, 'MAIN_TENANT', '2027-02-01', NULL),
  (109, 108, 109, 'MAIN_TENANT', '2017-01-01', '2019-12-31');
INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (101, 1, 1, 1.0, '2025-08-01', NULL),
  (102, 1, 16, 1.0, '2025-08-01', NULL),
  (201, 2, 1, 1.0, '2023-05-15', '2025-07-31'),
  (202, 2, 16, 1.0, '2023-05-15', '2025-07-31'),
  (301, 3, 2, 1.0, '2023-07-01', NULL),
  (302, 3, 14, 1.0, '2023-07-01', NULL),
  (303, 3, 22, 1.0, '2023-07-01', NULL),
  (304, 3, 21, 0.5, '2023-07-01', NULL),
  (401, 4, 3, 1.0, '2020-11-01', NULL),
  (402, 4, 13, 1.0, '2020-11-01', NULL),
  (501, 5, 4, 1.0, '2023-08-01', NULL),
  (502, 5, 15, 1.0, '2023-08-01', NULL),
  (601, 6, 5, 1.0, '2022-04-01', NULL),
  (602, 6, 11, 1.0, '2022-04-01', NULL),
  (701, 7, 6, 1.0, '2022-07-01', NULL),
  (702, 7, 12, 1.0, '2022-07-01', NULL),
  (703, 7, 31, 1.0, '2022-07-01', NULL),
  (1001, 101, 101, 1, '2022-04-01', NULL),
  (1002, 101, 107, 1, '2022-04-01', NULL),
  (1003, 102, 102, 1, '2024-02-01', NULL),
  (1004, 103, 103, 1, '2023-09-01', NULL),
  (1005, 104, 104, 1, '2021-06-01', '2027-01-31'),
  (1006, 105, 105, 1, '2023-01-01', '2026-06-30'),
  (1007, 106, 106, 1, '2027-01-01', NULL),
  (1008, 107, 105, 1, '2027-02-01', NULL),
  (1009, 108, 105, 1, '2017-01-01', '2019-12-31');

-- ----------------------------------------------------------------------------------------------------
-- Conditions and rent components
INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, '2025-08-01', NULL, 1, 'OTHER'),
  (2, 2, '2023-05-15', '2025-07-31', 2, 'OTHER'),
  (3, 3, '2023-07-01', '2025-04-30', 2, 'OTHER'),
  (4, 3, '2025-05-01', NULL, 1, 'OTHER'),
  (5, 4, '2020-11-01', NULL, 1, 'OTHER'),
  (6, 5, '2023-08-01', NULL, 1, 'OTHER'),
  (7, 6, '2022-04-01', '2025-10-31', 1, 'OTHER'),
  (8, 6, '2025-11-01', NULL, 1, 'OTHER'),
  (9, 7, '2022-07-01', NULL, 4, 'OTHER'),
  (10, 101, '2022-04-01', NULL, 1, 'OTHER'),
  (11, 102, '2024-02-01', NULL, 1, 'OTHER'),
  (12, 103, '2023-09-01', NULL, 3, 'OTHER'),
  (13, 104, '2021-06-01', '2027-01-31', 2, 'OTHER'),
  (14, 105, '2023-01-01', '2026-06-30', 1, 'OTHER'),
  (15, 106, '2027-01-01', NULL, 2, 'OTHER'),
  (16, 107, '2027-02-01', NULL, 1, 'OTHER'),
  (17, 108, '2017-01-01', '2019-12-31', 1, 'OTHER');
INSERT INTO rent_component (id, condition_period_id, component_type, monthly_amount) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, 'BASE_RENT', 533.5),
  (2, 1, 'PREPAYMENT_OPERATING', 40.0),
  (3, 1, 'PREPAYMENT_HEATING', 100.0),
  (4, 1, 'PREPAYMENT_UTILITIES', 40.0),
  (5, 2, 'BASE_RENT', 533.5),
  (6, 2, 'PREPAYMENT_OPERATING', 40.0),
  (7, 2, 'PREPAYMENT_HEATING', 130.0),
  (8, 2, 'PREPAYMENT_UTILITIES', 40.0),
  (9, 3, 'BASE_RENT', 870.5),
  (10, 3, 'PREPAYMENT_OPERATING', 65.0),
  (11, 3, 'PREPAYMENT_HEATING', 105.0),
  (12, 3, 'PREPAYMENT_UTILITIES', 60.0),
  (13, 4, 'BASE_RENT', 870.5),
  (14, 4, 'PREPAYMENT_OPERATING', 65.0),
  (15, 4, 'PREPAYMENT_HEATING', 105.0),
  (16, 4, 'PREPAYMENT_UTILITIES', 60.0),
  (17, 5, 'BASE_RENT', 533.5),
  (18, 5, 'PREPAYMENT_OPERATING', 40.0),
  (19, 5, 'PREPAYMENT_HEATING', 70.0),
  (20, 5, 'PREPAYMENT_UTILITIES', 40.0),
  (21, 6, 'BASE_RENT', 780.5),
  (22, 6, 'PREPAYMENT_OPERATING', 65.0),
  (23, 6, 'PREPAYMENT_HEATING', 115.0),
  (24, 6, 'PREPAYMENT_UTILITIES', 40.0),
  (25, 7, 'BASE_RENT', 505.0),
  (26, 7, 'PREPAYMENT_OPERATING', 40.0),
  (27, 7, 'PREPAYMENT_HEATING', 115),
  (28, 7, 'PREPAYMENT_UTILITIES', 40.0),
  (29, 8, 'BASE_RENT', 505.0),
  (30, 8, 'PREPAYMENT_OPERATING', 40.0),
  (31, 8, 'PREPAYMENT_HEATING', 120),
  (32, 8, 'PREPAYMENT_UTILITIES', 40.0),
  (33, 9, 'BASE_RENT', 743.5),
  (34, 9, 'PREPAYMENT_OPERATING', 65.0),
  (35, 9, 'PREPAYMENT_HEATING', 95.0),
  (36, 9, 'PREPAYMENT_UTILITIES', 60.0),
  (37, 10, 'BASE_RENT', 520),
  (38, 10, 'PREPAYMENT_OPERATING', 90),
  (39, 10, 'PREPAYMENT_HEATING', 80),
  (40, 11, 'BASE_RENT', 480),
  (41, 11, 'PREPAYMENT_OPERATING', 80),
  (42, 11, 'PREPAYMENT_HEATING', 70),
  (43, 12, 'BASE_RENT', 710),
  (44, 12, 'PREPAYMENT_OPERATING', 130),
  (45, 12, 'PREPAYMENT_HEATING', 110),
  (46, 13, 'BASE_RENT', 600),
  (47, 13, 'PREPAYMENT_OPERATING', 100),
  (48, 13, 'PREPAYMENT_HEATING', 90),
  (49, 14, 'BASE_RENT', 450),
  (50, 14, 'PREPAYMENT_OPERATING', 75),
  (51, 14, 'PREPAYMENT_HEATING', 65),
  (52, 15, 'BASE_RENT', 640),
  (53, 15, 'PREPAYMENT_OPERATING', 110),
  (54, 15, 'PREPAYMENT_HEATING', 95),
  (55, 16, 'BASE_RENT', 470),
  (56, 16, 'PREPAYMENT_OPERATING', 80),
  (57, 16, 'PREPAYMENT_HEATING', 70),
  (58, 17, 'BASE_RENT', 390),
  (59, 17, 'PREPAYMENT_OPERATING', 60),
  (60, 17, 'PREPAYMENT_HEATING', 50);

-- ----------------------------------------------------------------------------------------------------
-- Deposits (V-D-102 is paid in part only)
INSERT INTO deposit (id, lease_id, deposit_type, amount) OVERRIDING SYSTEM VALUE VALUES
  (1, 101, 'CASH', 1560),
  (2, 102, 'DEPOSIT_ACCOUNT', 1440),
  (3, 103, 'GUARANTEE', 2130),
  (4, 104, 'CASH', 1800),
  (5, 105, 'CASH', 1350);
INSERT INTO deposit_payment (id, deposit_id, received_on, amount) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, '2022-04-01', 1560),
  (2, 2, '2024-02-01', 480),
  (3, 3, '2023-09-01', 2130),
  (4, 4, '2021-06-01', 1800),
  (5, 5, '2023-01-01', 1350);

-- ----------------------------------------------------------------------------------------------------
-- Charges January 2025 to December 2026, due on the 3rd of the month
INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)
SELECT c.lease_id, m::date, m::date + 2, r.component_type, sum(r.monthly_amount), 'MONTHLY'
FROM condition_period c
JOIN lease l ON l.id = c.lease_id AND NOT l.draft
JOIN rent_component r ON r.condition_period_id = c.id
CROSS JOIN generate_series(timestamp '2025-01-01', timestamp '2026-12-01', interval '1 month') m
WHERE m >= date_trunc('month', greatest(c.valid_from, l.start_date)::timestamp)
  AND m <= coalesce(least(c.valid_to, l.end_date), date '9999-01-01')
  AND r.monthly_amount > 0
GROUP BY c.lease_id, m, r.component_type
ORDER BY c.lease_id, m;

-- ----------------------------------------------------------------------------------------------------
-- Payments: everyone pays on the due date, except
-- V-D-102: November in part, December not at all. V-D-103: nothing since October.
INSERT INTO payment (lease_id, payment_date, amount, remittance_info)
SELECT lease_id, due_date, sum(amount), 'Miete ' || to_char(month, 'MM/YYYY')
FROM charge
WHERE NOT (lease_id = 102 AND month >= date '2026-11-01')
  AND NOT (lease_id = 103 AND month >= date '2026-10-01')
GROUP BY lease_id, month, due_date
ORDER BY lease_id, month;

INSERT INTO payment_allocation (payment_id, charge_id, amount)
SELECT p.id, c.id, c.amount
FROM payment p
JOIN charge c ON c.lease_id = p.lease_id AND c.due_date = p.payment_date;

-- the part payment of V-D-102
INSERT INTO payment (lease_id, payment_date, amount, remittance_info) VALUES (102, '2026-11-04', 300, 'Teilzahlung 11/2026');
INSERT INTO payment_allocation (payment_id, charge_id, amount)
SELECT currval(pg_get_serial_sequence('payment', 'id')), id, 300
FROM charge WHERE lease_id = 102 AND month = date '2026-11-01' AND charge_type = 'BASE_RENT';

-- an open payment that still has to be assigned to a lease (F-21)
INSERT INTO payment (lease_id, payment_date, amount, remittance_info)
VALUES (NULL, '2026-12-04', 650, 'Miete Dezember, Verwendungszweck unklar');

-- ----------------------------------------------------------------------------------------------------
-- Operating costs 2025 of REF-31 (reference values) and a few of 2026
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 1, 1, 2025, t.id, k.id, 'Brauchwasser', 'Verbrauchsabhängige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 2 AND k.code = 'MSE' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 2, 1, 2025, t.id, k.id, 'Schmutzwasser', 'Verbrauchsabhängige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 3 AND k.code = 'MSE' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 3, 1, 2025, t.id, k.id, 'Niederschlagswasser', 'Verbrauchsabhängige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 3 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 4, 1, 2025, t.id, k.id, 'Gemeinstrom', 'Verbrauchsabhängige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 11 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 5, 1, 2025, t.id, k.id, 'Grundsteuer B', 'Grundabgaben' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 1 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 6, 1, 2025, t.id, k.id, 'Abfallentsorgung', 'Grundabgaben' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 8 AND k.code = 'MSE' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 7, 1, 2025, t.id, k.id, 'Straßenreinigung', 'Grundabgaben' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 8 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 8, 1, 2025, t.id, k.id, 'Winterdienst', 'Grundabgaben' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 8 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 9, 1, 2025, t.id, k.id, 'Gebäude- und Elementarversicherung', 'Versicherungen' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 13 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 10, 1, 2025, t.id, k.id, 'Haftpflichtversicherung Öltank', 'Versicherungen' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 13 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 11, 1, 2025, t.id, k.id, 'Hausmeisterservice Winterdienst', 'Sonstige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 14 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 12, 1, 2025, t.id, k.id, 'Hausmeisterservice Gartenarbeiten', 'Sonstige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 10 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 13, 1, 2025, t.id, k.id, 'Wartung Heizung', 'Sonstige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 17 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 14, 1, 2025, t.id, k.id, 'Schornsteinfeger', 'Sonstige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 12 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 15, 1, 2025, t.id, k.id, 'Sat-Anlage Wartung', 'Sonstige Kosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 15 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 16, 1, 2025, t.id, k.id, 'Wärmezählermiete inkl. Sammler', 'Heizung' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 4 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 17, 1, 2025, t.id, k.id, 'Abrechnungsservice', 'Heizung' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 4 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 18, 1, 2026, t.id, k.id, 'Grundsteuer', 'Sonstige Betriebskosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 1 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 19, 1, 2026, t.id, k.id, 'Gebäudeversicherung', 'Versicherungen' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 13 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 20, 2, 2026, t.id, k.id, 'Grundsteuer', 'Sonstige Betriebskosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 1 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name, cost_group) OVERRIDING SYSTEM VALUE
  SELECT 21, 2, 2026, t.id, k.id, 'Allgemeinstrom', 'Sonstige Betriebskosten' FROM cost_type t, allocation_key k WHERE t.betrkv_number = 11 AND k.code = 'NHN' ORDER BY t.id LIMIT 1;
INSERT INTO invoice (id, cost_item_id, invoice_date, invoice_number, service_from, service_to, amount) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, '2025-12-31', 'RE-2025-001', '2025-01-01', '2025-12-31', 1016.16),
  (2, 2, '2025-12-31', 'RE-2025-002', '2025-01-01', '2025-12-31', 1000.32),
  (3, 3, '2025-12-31', 'RE-2025-003', '2025-01-01', '2025-12-31', 0.0),
  (4, 4, '2025-12-31', 'RE-2025-004', '2025-01-01', '2025-12-31', 508.61),
  (5, 5, '2025-12-31', 'RE-2025-005', '2025-01-01', '2025-12-31', 1881.12),
  (6, 6, '2025-12-31', 'RE-2025-006', '2025-01-01', '2025-12-31', 1474.44),
  (7, 7, '2025-12-31', 'RE-2025-007', '2025-01-01', '2025-12-31', 103.16),
  (8, 8, '2025-12-31', 'RE-2025-008', '2025-01-01', '2025-12-31', 12.13),
  (9, 9, '2025-12-31', 'RE-2025-009', '2025-01-01', '2025-12-31', 1686.67),
  (10, 10, '2025-12-31', 'RE-2025-010', '2025-01-01', '2025-12-31', 0.0),
  (11, 11, '2025-12-31', 'RE-2025-011', '2025-01-01', '2025-12-31', 473.4),
  (12, 12, '2025-12-31', 'RE-2025-012', '2025-01-01', '2025-12-31', 360.0),
  (13, 13, '2025-12-31', 'RE-2025-013', '2025-01-01', '2025-12-31', 0.0),
  (14, 14, '2025-12-31', 'RE-2025-014', '2025-01-01', '2025-12-31', 89.42),
  (15, 15, '2025-12-31', 'RE-2025-015', '2025-01-01', '2025-12-31', 0.0),
  (16, 16, '2025-12-31', 'RE-2025-016', '2025-01-01', '2025-12-31', 166.12),
  (17, 17, '2025-12-31', 'RE-2025-017', '2025-01-01', '2025-12-31', 347.86),
  (18, 18, '2026-11-30', 'RE-2026-018', '2026-01-01', '2026-12-31', 812.4),
  (19, 19, '2026-11-30', 'RE-2026-019', '2026-01-01', '2026-12-31', 964.0),
  (20, 20, '2026-11-30', 'RE-2026-020', '2026-01-01', '2026-12-31', 540.0),
  (21, 21, '2026-11-30', 'RE-2026-021', '2026-01-01', '2026-12-31', 318.75);

-- ----------------------------------------------------------------------------------------------------
-- Heating 2025 (wood pellets, FIFO) and heat meter values
INSERT INTO fuel_stock_reading (id, property_id, reading_date, quantity, stock_value) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, '2024-12-31', 9441, 2862.23),
  (2, 1, '2025-12-31', 11065, NULL);
INSERT INTO fuel_delivery (id, property_id, delivery_date, supplier, quantity, unit, amount) OVERRIDING SYSTEM VALUE VALUES
  (1, 1, '2025-06-15', 'Pellets Demo GmbH', 8800, 'kg', 2587.2);
INSERT INTO consumption_reading (property_id, year, allocation_key_id, rental_unit_id, lease_unit_id, reading_value)
SELECT 1, 2025, k.id, v.unit, v.lease_unit, v.value
FROM allocation_key k, (VALUES
  (1, 101, 1904.017),
  (16, 102, 0),
  (1, 201, 2793.524),
  (16, 202, 0),
  (2, 301, 6074.854),
  (14, 302, 0),
  (22, 303, 0),
  (21, 304, 0),
  (3, 401, 2683.372),
  (13, 402, 0),
  (4, 501, 2213.661),
  (15, 502, 0),
  (5, 601, 2556.047),
  (11, 602, 0),
  (6, 701, 2766.074),
  (12, 702, 0),
  (31, 703, 0)
) v(unit, lease_unit, value)
WHERE k.code = 'WVZ';
-- the vacant garage has no meter: value 0
INSERT INTO consumption_reading (property_id, year, allocation_key_id, rental_unit_id, reading_value)
SELECT 1, 2025, k.id, u.id, 0 FROM allocation_key k, rental_unit u
WHERE k.code = 'WVZ' AND u.property_id = 1 AND u.code = 'Garage L';
-- DEMO-2 settled 2019 in ImmoMaster: V-D-108 (ended 31.12.2019) is the candidate of the deletion run (E-11)
INSERT INTO settlement_period (id, property_id, year, period_start, period_end, status, released_at, released_by, release_number)
OVERRIDING SYSTEM VALUE VALUES (1, 2, 2019, '2019-01-01', '2019-12-31', 'CLOSED', '2020-03-15 10:00:00+01', 'demo', 1);
INSERT INTO settlement_booking (lease_id, settlement_period_id, release_number, period_start, period_end, balance, booked_on)
VALUES (108, 1, 1, '2019-01-01', '2019-12-31', 0, '2020-03-15');

-- ----------------------------------------------------------------------------------------------------
-- New records must not collide with the ids above
SELECT setval(pg_get_serial_sequence(t, 'id'), greatest(coalesce(max_id, 0), 1000))
FROM (VALUES ('property'), ('rental_unit'), ('unit_block'), ('person'), ('lease'), ('lease_party'), ('lease_unit'),
             ('condition_period'), ('rent_component'), ('deposit'), ('deposit_payment'), ('cost_item'), ('invoice'),
             ('fuel_stock_reading'), ('fuel_delivery'), ('settlement_period')) AS x(t)
CROSS JOIN LATERAL (SELECT (xpath('/row/m/text()', query_to_xml('SELECT max(id) AS m FROM ' || x.t, false, true, '')))[1]::text::bigint AS max_id) y;
SELECT setval('person_number_seq', 5000);

COMMIT;

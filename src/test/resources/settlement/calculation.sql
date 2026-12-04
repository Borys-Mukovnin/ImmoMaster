-- Calculation run (F-42, F-43). Cost data comes from the test's InMemoryCostService; cost items that
-- end up in settlement lines exist here too (FK). Fixed IDs 97xx; rolled back.
--   9701: W1 (60 m²) let to V-C-1 all year, W2 (40 m²) vacant; Grundsteuer 1,000 € by NHN.
--   9702: H1 (50 m²) let to V-C-2 all year; heating 1,000 € (70 % WVZ, base NHN).
--   9703: like 9701 but with a FEST cost item (pre-check error).
--   9704: Z1 (50 m²) let to V-C-4; a heating item of 166.12 € that the heating split does not contain.
--   9705: G1 (50 m²) let to V-C-5; a cost item without invoices (pre-check warning).
--   9706: C1 (50 m²) let to V-C-6; heating like 9702 plus 200 € CO2 costs, 40 % of them the landlord's.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9701, 'Rechenhaus', 'Teststraße', '97', '42651', 'Solingen'),
       (9702, 'Heizhaus', 'Teststraße', '98', '42651', 'Solingen'),
       (9703, 'Festhaus', 'Teststraße', '99', '42651', 'Solingen'),
       (9704, 'Summenhaus', 'Teststraße', '100', '42651', 'Solingen'),
       (9705, 'Warnhaus', 'Teststraße', '101', '42651', 'Solingen'),
       (9706, 'CO2-Haus', 'Teststraße', '102', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (9711, 9701, 'W1', 'APARTMENT', 60),
       (9712, 9701, 'W2', 'APARTMENT', 40),
       (9713, 9702, 'H1', 'APARTMENT', 50),
       (9714, 9703, 'F1', 'APARTMENT', 50),
       (9715, 9704, 'Z1', 'APARTMENT', 50),
       (9716, 9705, 'G1', 'APARTMENT', 50),
       (9717, 9706, 'C1', 'APARTMENT', 50);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (9721, 'V-C-1', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9722, 'V-C-2', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9723, 'V-C-3', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9724, 'V-C-4', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9725, 'V-C-5', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9726, 'V-C-6', 'RESIDENTIAL', '2025-01-01', NULL, FALSE);
INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from) OVERRIDING SYSTEM VALUE VALUES
  (9731, 9721, 9711, 1, '2025-01-01'),
  (9732, 9722, 9713, 1, '2025-01-01'),
  (9733, 9723, 9714, 1, '2025-01-01'),
  (9734, 9724, 9715, 1, '2025-01-01'),
  (9735, 9725, 9716, 1, '2025-01-01'),
  (9736, 9726, 9717, 1, '2025-01-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (9741, 9721, '2025-01-01', 2, 'NEW_LEASE'),
       (9742, 9722, '2025-01-01', 2, 'NEW_LEASE'),
       (9743, 9723, '2025-01-01', 2, 'NEW_LEASE'),
       (9744, 9724, '2025-01-01', 2, 'NEW_LEASE'),
       (9745, 9725, '2025-01-01', 2, 'NEW_LEASE'),
       (9746, 9726, '2025-01-01', 2, 'NEW_LEASE');
INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name) OVERRIDING SYSTEM VALUE
VALUES (9751, 9701, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 1),
        (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Grundsteuer'),
       (9755, 9705, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 1),
        (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Gartenpflege');

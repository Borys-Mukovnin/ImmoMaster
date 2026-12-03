-- Consumption readings (#68, F-36). Fixed IDs in the 88xx range so the data can't clash with other test data.
-- Year 2025 in property 8801:
--   W_1: V-CR-1 all year (lease unit 8851)
--   W_2: V-CR-2 until 30.06.2025 (lease unit 8852), vacant from 01.07.2025
--   W_3: vacant all year; only a draft V-CR-D (not usage)
--   W_4: V-CR-OLD ended 31.12.2024 (lease unit 8854), V-CR-3 all year (lease unit 8855)
-- Property 8802 has unit X_1 with V-CR-X (lease unit 8856).

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8801, 'Messhaus', 'Teststraße', '68', '42651', 'Solingen'),
  (8802, 'Nebenhaus', 'Teststraße', '69', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8811, 8801, 'W_1', 'APARTMENT', 50), (8812, 8801, 'W_2', 'APARTMENT', 60),
  (8813, 8801, 'W_3', 'APARTMENT', 70), (8814, 8801, 'W_4', 'APARTMENT', 80),
  (8815, 8802, 'X_1', 'APARTMENT', 40);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8831, 'V-CR-1', 'RESIDENTIAL', '2024-01-01', NULL, FALSE),
  (8832, 'V-CR-2', 'RESIDENTIAL', '2024-01-01', '2025-06-30', FALSE),
  (8833, 'V-CR-D', 'RESIDENTIAL', '2025-01-01', NULL, TRUE),
  (8834, 'V-CR-OLD', 'RESIDENTIAL', '2023-01-01', '2024-12-31', FALSE),
  (8835, 'V-CR-3', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8836, 'V-CR-X', 'RESIDENTIAL', '2024-01-01', NULL, FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (8851, 8831, 8811, 1, '2024-01-01', NULL),
  (8852, 8832, 8812, 1, '2024-01-01', '2025-06-30'),
  (8853, 8833, 8813, 1, '2025-01-01', NULL),
  (8854, 8834, 8814, 1, '2023-01-01', '2024-12-31'),
  (8855, 8835, 8814, 1, '2025-01-01', NULL),
  (8856, 8836, 8815, 1, '2024-01-01', NULL);

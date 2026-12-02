-- Payments and lease suggestion (F-21). Fixed IDs in the 80xx range; every test is rolled back.
-- Person IBANs are set encrypted by the test (IbanCipher), not here.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (8001, 'Zahlungshaus', 'Teststraße', '40', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8011, 8001, 'P1', 'APARTMENT', 50), (8012, 8001, 'P2', 'APARTMENT', 50),
  (8013, 8001, 'P3', 'APARTMENT', 50), (8014, 8001, 'P4', 'APARTMENT', 50),
  (8015, 8001, 'P5', 'APARTMENT', 50), (8016, 8001, 'P6', 'APARTMENT', 50);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8021, NULL, 'Zahler A'), (8022, NULL, 'Zahler B'), (8023, NULL, 'Ohne Konto'),
  (8024, NULL, 'Ehemaliger Mieter');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8031, 'V-P-001', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8032, 'V-P-002', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8033, 'V-P-003', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8034, 'V-P-OLD', 'RESIDENTIAL', '2020-01-01', '2024-12-31', FALSE),
  (8035, 'V-P-009', 'RESIDENTIAL', '2025-01-01', NULL, TRUE),
  (8036, 'V-P-ENDED', 'RESIDENTIAL', '2023-01-01', '2024-12-31', FALSE);

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to) VALUES
  (8031, 8011, 1, '2025-01-01', NULL), (8032, 8012, 1, '2025-01-01', NULL),
  (8033, 8013, 1, '2025-01-01', NULL), (8034, 8014, 1, '2020-01-01', '2024-12-31'),
  (8035, 8015, 1, '2025-01-01', NULL), (8036, 8016, 1, '2023-01-01', '2024-12-31');

-- A is party of 8031 and of the ended 8034; B of 8032 and 8033 (ambiguous IBAN); C of the draft.
INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8031, 8021, 'MAIN_TENANT', '2025-01-01', NULL),
  (8034, 8021, 'MAIN_TENANT', '2020-01-01', '2024-12-31'),
  (8032, 8022, 'MAIN_TENANT', '2025-01-01', NULL),
  (8033, 8022, 'CO_TENANT', '2025-01-01', NULL),
  (8035, 8023, 'MAIN_TENANT', '2025-01-01', NULL),
  (8036, 8024, 'MAIN_TENANT', '2023-01-01', '2024-12-31');

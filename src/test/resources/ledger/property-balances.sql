-- Balances of a property (F-23), on top of account-statement.sql (property 8501, lease 8521 with T-20).
-- 8523 pays too much, 8524 ended on 31.10.2025 and is settled, 8525 belongs to another property,
-- 8526 starts on 01.12.2025.
INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE
VALUES (8502, 'Nachbarhaus', 'Teststraße', '86', '42651', 'Solingen', FALSE);
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (8513, 8501, 'KA2', 'APARTMENT', 40), (8514, 8501, 'KA3', 'APARTMENT', 30),
       (8516, 8501, 'KA4', 'APARTMENT', 30), (8515, 8502, 'NB1', 'APARTMENT', 30);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (8523, 'V-KA-02', 'RESIDENTIAL', '2025-10-01', NULL, FALSE),
       (8524, 'V-KA-03', 'RESIDENTIAL', '2025-10-01', '2025-10-31', FALSE),
       (8526, 'V-KA-04', 'RESIDENTIAL', '2025-12-01', NULL, FALSE),
       (8525, 'V-NB-01', 'RESIDENTIAL', '2025-10-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to) VALUES
  (8523, 8513, 1, '2025-10-01', NULL), (8524, 8514, 1, '2025-10-01', '2025-10-31'),
  (8525, 8515, 1, '2025-10-01', NULL), (8526, 8516, 1, '2025-12-01', NULL);
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (8533, 8523, '2025-10-01', 1, 'NEW_LEASE'), (8534, 8524, '2025-10-01', 1, 'NEW_LEASE'),
       (8535, 8525, '2025-10-01', 1, 'NEW_LEASE');
INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (8533, 'BASE_RENT', 300), (8534, 'BASE_RENT', 200), (8535, 'BASE_RENT', 999);
INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8543, 'Zora', 'Vorauszahler'), (8544, 'Ömer', 'Ausgezogen'), (8545, 'Nora', 'Nachbar');
INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8523, 8543, 'MAIN_TENANT', '2025-10-01', NULL),
  (8524, 8544, 'MAIN_TENANT', '2025-10-01', '2025-10-31'),
  (8525, 8545, 'MAIN_TENANT', '2025-10-01', NULL),
  (8526, 8545, 'MAIN_TENANT', '2025-12-01', NULL);

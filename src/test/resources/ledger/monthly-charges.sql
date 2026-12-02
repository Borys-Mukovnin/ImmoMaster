-- Monthly charges (F-20). Fixed IDs in the 99xx range; committed for the listener test and removed by
-- monthly-charges-cleanup.sql after the test class.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9901, 'Sollstellungshaus', 'Teststraße', '30', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9911, 9901, 'T17', 'APARTMENT', 50), (9912, 9901, 'MID', 'APARTMENT', 60),
  (9913, 9901, 'END', 'APARTMENT', 40), (9914, 9901, 'DRAFT', 'APARTMENT', 40),
  (9915, 9901, 'EVT', 'APARTMENT', 40), (9916, 9901, 'G1', 'GARAGE', NULL),
  (9917, 9901, 'SP1', 'PARKING_SPACE', NULL);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (9921, 'V-C-T17', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (9922, 'V-C-MID', 'RESIDENTIAL', '2025-03-15', NULL, FALSE),
  (9923, 'V-C-END', 'RESIDENTIAL', '2024-02-15', '2024-06-10', FALSE),
  (9924, 'V-C-DRAFT', 'RESIDENTIAL', '2025-01-01', NULL, TRUE),
  (9925, 'V-C-EVT', 'RESIDENTIAL', '2026-01-01', NULL, FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (9941, 9921, 9911, 1, '2025-01-01', NULL), (9942, 9921, 9916, 1, '2025-01-01', NULL),
  (9943, 9921, 9917, 1, '2025-01-01', NULL), (9944, 9922, 9912, 1, '2025-03-15', NULL),
  (9945, 9923, 9913, 1, '2024-02-15', '2024-06-10'), (9946, 9924, 9914, 1, '2025-01-01', NULL),
  (9947, 9925, 9915, 1, '2026-01-01', NULL);

-- T-17: Mieter12, base rent 360 -> 385 from 01.11.2025 (prepayments as in the reference property).
INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (9931, 9921, '2025-01-01', '2025-10-31', 1, 'NEW_LEASE'),
  (9932, 9921, '2025-11-01', NULL, 1, 'RENT_CHANGE'),
  (9933, 9922, '2025-03-15', NULL, 1, 'NEW_LEASE'),
  (9934, 9923, '2024-02-15', NULL, 1, 'NEW_LEASE'),
  (9935, 9924, '2025-01-01', NULL, 1, 'NEW_LEASE'),
  (9936, 9925, '2026-01-01', NULL, 1, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, lease_unit_id, component_type, monthly_amount) VALUES
  (9931, NULL, 'BASE_RENT', 360), (9931, NULL, 'PREPAYMENT_OPERATING', 130),
  (9931, 9942, 'ADDITIONAL_RENT', 40), (9931, 9943, 'ADDITIONAL_RENT', 17.50),
  (9932, NULL, 'BASE_RENT', 385), (9932, NULL, 'PREPAYMENT_OPERATING', 110),
  (9932, 9942, 'ADDITIONAL_RENT', 40), (9932, 9943, 'ADDITIONAL_RENT', 17.50),
  (9933, NULL, 'BASE_RENT', 500),
  (9934, NULL, 'BASE_RENT', 290),
  (9935, NULL, 'BASE_RENT', 999),
  (9936, NULL, 'BASE_RENT', 100);

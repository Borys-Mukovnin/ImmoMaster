-- OccupancyService (#27, F-16, BR-03, E-10). Fixed IDs in the 89xx range so the data can't clash with other test data.
-- EG_L: V-O-014 from 01.08.2025 open-ended (UC-04 7a).
-- Garage_L: V-O-HALF holds 0.5 from 01.01.2025 (T-15).
-- OG_R: V-O-TERM's unit is stored open-ended, but the lease ended on 31.05.2025 (unit ends with the lease).
-- SP_1: only the draft V-O-DRAFT from 01.01.2025.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8901, 'Belegungshaus', 'Teststraße', '30', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8911, 8901, 'EG_L', 'APARTMENT', 58), (8912, 8901, 'Garage_L', 'GARAGE', NULL),
  (8913, 8901, 'OG_R', 'APARTMENT', 64), (8914, 8901, 'SP_1', 'PARKING_SPACE', NULL);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8931, 'V-O-014', 'RESIDENTIAL', '2025-08-01', NULL, FALSE),
  (8932, 'V-O-HALF', 'GARAGE_PARKING', '2025-01-01', NULL, FALSE),
  (8933, 'V-O-TERM', 'RESIDENTIAL', '2025-01-01', '2025-05-31', FALSE),
  (8934, 'V-O-DRAFT', 'GARAGE_PARKING', '2025-01-01', NULL, TRUE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (8951, 8931, 8911, 1, '2025-08-01', NULL),
  (8952, 8932, 8912, 0.5, '2025-01-01', NULL),
  (8953, 8933, 8913, 1, '2025-01-01', NULL),
  (8954, 8934, 8914, 1, '2025-01-01', NULL);

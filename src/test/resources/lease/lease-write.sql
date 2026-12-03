-- LeaseWriteService (#28, F-10). Fixed IDs in the 87xx range so the data can't clash with other test data.
-- Property 8701 with apartment EG_L, garage GA_1 and parking space SP_1; property 8702 with apartment OG.
-- Existing numbers: V-2025-013 (occupies EG_L from 01.08.2025), V-2024-099 and an imported number.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8701, 'Anlegehaus', 'Teststraße', '40', '42651', 'Solingen'),
  (8702, 'Nachbarhaus', 'Teststraße', '41', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8711, 8701, 'EG_L', 'APARTMENT', 58), (8712, 8701, 'GA_1', 'GARAGE', NULL),
  (8713, 8701, 'SP_1', 'PARKING_SPACE', NULL), (8714, 8702, 'OG', 'APARTMENT', 64);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8721, 'Anna', 'Anlegemieterin'), (8722, 'Bernd', 'Anlegemieter');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8731, 'V-2025-013', 'RESIDENTIAL', '2025-08-01', NULL, FALSE),
  (8732, 'V-2024-099', 'GARAGE_PARKING', '2024-01-01', '2024-12-31', FALSE),
  (8733, 'ALT-2025-500', 'GARAGE_PARKING', '2025-01-01', '2025-01-31', FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (8751, 8731, 8711, 1, '2025-08-01', NULL);

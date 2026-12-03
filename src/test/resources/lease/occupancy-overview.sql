-- Occupancy overview (#34, F-03, E-10). Fixed IDs in the 87xx range so the data can't clash with other test data.
-- Reference date in the tests: 01.03.2026.
-- A_RENT: V-OV-1 open-ended, tenant Anna Muster  -> vermietet
-- B_TERM: V-OV-2 terminated on 20.01.2026, ends 30.06.2026, tenant Ben Beispiel -> gekündigt
-- C_FREE: V-OV-0 ended 31.12.2025 -> frei, history 1
-- D_BLOCK: unit block 01.02.-30.04.2026 "Wasserschaden" -> gesperrt
-- E_DRAFT: only the draft V-OV-D -> frei
-- G_1 (garage): no lease -> frei

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8701, 'Übersichtshaus', 'Teststraße', '34', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8711, 8701, 'A_RENT', 'APARTMENT', 58.5), (8712, 8701, 'B_TERM', 'APARTMENT', 64),
  (8713, 8701, 'C_FREE', 'APARTMENT', 40), (8714, 8701, 'D_BLOCK', 'APARTMENT', 72),
  (8715, 8701, 'E_DRAFT', 'APARTMENT', 30), (8716, 8701, 'G_1', 'GARAGE', NULL);

INSERT INTO unit_block (rental_unit_id, valid_from, valid_to, reason) VALUES
  (8714, '2026-02-01', '2026-04-30', 'Wasserschaden');

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8721, 'Anna', 'Muster'), (8722, 'Ben', 'Beispiel'), (8723, 'Carla', 'Früher');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8731, 'V-OV-1', 'RESIDENTIAL', '2024-01-01', NULL, FALSE),
  (8733, 'V-OV-0', 'RESIDENTIAL', '2023-01-01', '2025-12-31', FALSE),
  (8734, 'V-OV-D', 'RESIDENTIAL', '2026-01-01', NULL, TRUE);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, termination_received_on, terminated_by, draft)
  OVERRIDING SYSTEM VALUE VALUES (8732, 'V-OV-2', 'RESIDENTIAL', '2024-01-01', '2026-06-30', '2026-01-20', 'TENANT', FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (8751, 8731, 8711, 1, '2024-01-01', NULL),
  (8752, 8732, 8712, 1, '2024-01-01', '2026-06-30'),
  (8753, 8733, 8713, 1, '2023-01-01', '2025-12-31'),
  (8754, 8734, 8715, 1, '2026-01-01', NULL);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8731, 8721, 'MAIN_TENANT', '2024-01-01', NULL),
  (8732, 8722, 'MAIN_TENANT', '2024-01-01', '2026-06-30'),
  (8733, 8723, 'MAIN_TENANT', '2023-01-01', '2025-12-31');

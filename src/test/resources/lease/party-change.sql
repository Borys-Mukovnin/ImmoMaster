-- PartyChangeService (#31, F-12), on top of condition-change.sql (lease 8431, main tenant 8421 from 01.01.2025).
-- 8441: fixed term 2025 with main tenant 8422 and co-tenant 8423. 8442: garage lease. 8425: anonymized person.

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8416, 8401, 'W15', 'APARTMENT', 50), (8417, 8401, 'GA_16', 'GARAGE', NULL);

INSERT INTO person (id, first_name, last_name, city, anonymized_on) OVERRIDING SYSTEM VALUE VALUES
  (8422, 'Cécile', 'Mieter14a', NULL, NULL), (8423, 'Damiano', 'Mieter14b', NULL, NULL),
  (8424, 'Nora', 'Neupartei', 'Solingen', NULL), (8425, NULL, 'Anonymisiert', NULL, '2026-01-01');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8441, 'V-2025-441', 'RESIDENTIAL', '2025-01-01', '2025-12-31', FALSE),
  (8442, 'V-2025-442', 'GARAGE_PARKING', '2025-01-01', NULL, FALSE);

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to) VALUES
  (8441, 8416, 1, '2025-01-01', '2025-12-31'), (8442, 8417, 1, '2025-01-01', NULL);

INSERT INTO condition_period (lease_id, valid_from, valid_to, household_size, change_reason) VALUES
  (8441, '2025-01-01', NULL, 2, 'NEW_LEASE'), (8442, '2025-01-01', NULL, 0, 'NEW_LEASE');

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8441, 8422, 'MAIN_TENANT', '2025-01-01', '2025-12-31'),
  (8441, 8423, 'CO_TENANT', '2025-01-01', '2025-12-31'),
  (8442, 8421, 'MAIN_TENANT', '2025-01-01', NULL);

-- TerminationService (#32, F-13). Fixed IDs in the 79xx range so the data can't clash with other test data.
-- Property 7901 with apartments W1, W2 and garage GA_1.
-- 7931: W1 from 01.01.2019, open-ended; new conditions from 01.06.2027.
-- 7932: W2 fixed term 2026; 7934: W2 from 01.01.2027 (follow-up lease). 7933: draft. 7935: garage lease from 2010.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (7901, 'Kündigungshaus', 'Teststraße', '79', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (7911, 7901, 'W1', 'APARTMENT', 60), (7912, 7901, 'W2', 'APARTMENT', 50),
  (7913, 7901, 'GA_1', 'GARAGE', NULL), (7914, 7901, 'W3', 'APARTMENT', 40);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (7921, 'Kai', 'Kündiger'), (7922, 'Nora', 'Nachmieter');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (7931, 'V-2019-791', 'RESIDENTIAL', '2019-01-01', NULL, FALSE),
  (7932, 'V-2026-792', 'RESIDENTIAL', '2026-01-01', '2026-12-31', FALSE),
  (7933, 'V-2026-793', 'RESIDENTIAL', '2026-01-01', NULL, TRUE),
  (7934, 'V-2027-794', 'RESIDENTIAL', '2027-01-01', NULL, FALSE),
  (7935, 'V-2010-795', 'GARAGE_PARKING', '2010-01-01', NULL, FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (7951, 7931, 7911, 1, '2019-01-01', NULL), (7952, 7932, 7912, 1, '2026-01-01', '2026-12-31'),
  (7953, 7933, 7914, 1, '2026-01-01', NULL), (7954, 7934, 7912, 1, '2027-01-01', NULL),
  (7955, 7935, 7913, 1, '2010-01-01', NULL);

INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (7961, 7931, '2019-01-01', '2027-05-31', 1, 'NEW_LEASE'),
  (7962, 7931, '2027-06-01', NULL, 1, 'RENT_INCREASE'),
  (7963, 7932, '2026-01-01', '2026-12-31', 1, 'NEW_LEASE'),
  (7964, 7933, '2026-01-01', NULL, 1, 'NEW_LEASE'),
  (7965, 7934, '2027-01-01', NULL, 1, 'NEW_LEASE'),
  (7966, 7935, '2010-01-01', NULL, 0, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, lease_unit_id, component_type, monthly_amount) VALUES
  (7961, NULL, 'BASE_RENT', 400), (7962, NULL, 'BASE_RENT', 420), (7963, NULL, 'BASE_RENT', 380),
  (7964, NULL, 'BASE_RENT', 300), (7965, NULL, 'BASE_RENT', 390), (7966, NULL, 'BASE_RENT', 50);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (7931, 7921, 'MAIN_TENANT', '2019-01-01', NULL),
  (7932, 7922, 'MAIN_TENANT', '2026-01-01', '2026-12-31'),
  (7934, 7922, 'MAIN_TENANT', '2027-01-01', NULL),
  (7935, 7921, 'MAIN_TENANT', '2010-01-01', NULL);

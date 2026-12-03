-- LeaseAnonymizationService (#42, F-82, E-11, T-24). Fixed IDs in the 97xx range so the data can't clash with other test data.
-- V-A-11 (Mieter11, T-24): ended 30.06.2023, deposit with an offset note, also in the Envers history.
-- V-A-RUN: still running; Mieter11's former co-tenant 9722 left it on 31.12.2022.
-- V-A-DONE: ended 2022, already anonymized on 01.01.2025.
-- V-A-DRAFT: a draft for person 9723, starting 2026.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (9701, 'Löschhaus', 'Teststraße', '40', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9711, 9701, 'EG', 'APARTMENT', 70), (9712, 9701, 'OG', 'APARTMENT', 60),
  (9713, 9701, 'DG', 'APARTMENT', 50), (9714, 9701, 'G1', 'GARAGE', NULL);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (9721, NULL, 'Mieter11'), (9722, NULL, 'Mitmieter'), (9723, NULL, 'Neumieter');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft, anonymized_on) OVERRIDING SYSTEM VALUE VALUES
  (9731, 'V-A-11', 'RESIDENTIAL', '2020-01-01', '2023-06-30', FALSE, NULL),
  (9732, 'V-A-RUN', 'RESIDENTIAL', '2021-01-01', NULL, FALSE, NULL),
  (9733, 'V-A-DONE', 'RESIDENTIAL', '2019-01-01', '2022-12-31', FALSE, '2025-01-01'),
  (9734, 'V-A-DRAFT', 'GARAGE_PARKING', '2026-01-01', NULL, TRUE, NULL);

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to) VALUES
  (9731, 9711, 1, '2020-01-01', '2023-06-30'), (9732, 9712, 1, '2021-01-01', NULL),
  (9733, 9713, 1, '2019-01-01', '2022-12-31'), (9734, 9714, 1, '2026-01-01', NULL);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (9731, 9721, 'MAIN_TENANT', '2020-01-01', NULL),
  (9731, 9722, 'CO_TENANT', '2020-01-01', '2021-12-31'),
  (9732, 9722, 'MAIN_TENANT', '2021-01-01', '2022-12-31'),
  (9733, 9722, 'MAIN_TENANT', '2019-01-01', NULL),
  (9734, 9723, 'MAIN_TENANT', '2026-01-01', NULL);

INSERT INTO deposit (id, lease_id, deposit_type, amount, refund_date, refund_amount, offset_note) OVERRIDING SYSTEM VALUE VALUES
  (9741, 9731, 'CASH', 1500, '2023-09-30', 1200, 'Herr Mieter11: Schaden Küche verrechnet'),
  (9742, 9732, 'CASH', 1200, NULL, NULL, 'Bleibt');

INSERT INTO revinfo (rev, revtstmp) VALUES (970001, 0);
INSERT INTO deposit_aud (id, rev, revtype, lease_id, deposit_type, amount, offset_note) VALUES
  (9741, 970001, 1, 9731, 'CASH', 1500, 'Herr Mieter11: alte Notiz'),
  (9742, 970001, 1, 9732, 'CASH', 1200, 'Bleibt');

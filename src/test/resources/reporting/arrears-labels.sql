-- Labels for the arrears list (F-61) at reference date 10.12.2025.
-- Fixed IDs in the 98xx range so the data can't clash with other test data.

INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE VALUES
  (9801, 'Rückstandshaus A', 'Teststraße', '20', '42651', 'Solingen', TRUE),
  (9802, 'Rückstandshaus B', 'Teststraße', '21', '42651', 'Solingen', TRUE),
  (9803, 'Verkauftes Rückstandshaus', 'Teststraße', '22', '42651', 'Solingen', FALSE);

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9811, 9801, 'R1', 'APARTMENT', 60), (9812, 9801, 'RSP1', 'PARKING_SPACE', NULL),
  (9813, 9801, 'R2', 'APARTMENT', 60), (9814, 9801, 'R3', 'APARTMENT', 60);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (9821, 'Anna', 'Alt'), (9822, NULL, 'Erbengemeinschaft Berg'), (9823, 'Carl', 'Neu'),
  (9824, 'Dora', 'Mit'), (9825, 'Emil', 'Ende');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  -- Running lease; main tenant changed on 01.12. (Alt → Neu), co-tenant Mit is not shown.
  (9831, 'V-R-1', 'RESIDENTIAL', '2020-01-01', NULL, FALSE),
  -- Ended 31.10.: labelled as of its last day.
  (9832, 'V-R-2', 'RESIDENTIAL', '2020-01-01', '2025-10-31', FALSE),
  -- Main tenant and unit both ended before the lease: the last ones are used.
  (9833, 'V-R-3', 'RESIDENTIAL', '2020-01-01', '2025-12-31', FALSE),
  -- Main tenant left, the co-tenant stays: the co-tenant is shown.
  (9834, 'V-R-4', 'RESIDENTIAL', '2020-01-01', NULL, FALSE);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (9831, 9821, 'MAIN_TENANT', '2020-01-01', '2025-11-30'),
  (9831, 9823, 'MAIN_TENANT', '2025-12-01', NULL),
  (9831, 9824, 'CO_TENANT', '2020-01-01', NULL),
  (9832, 9822, 'MAIN_TENANT', '2020-01-01', NULL),
  (9832, 9825, 'MAIN_TENANT', '2020-01-01', '2025-10-31'),
  (9833, 9825, 'MAIN_TENANT', '2020-01-01', '2025-06-30'),
  (9834, 9821, 'MAIN_TENANT', '2020-01-01', '2025-11-30'),
  (9834, 9824, 'CO_TENANT', '2020-01-01', NULL);

INSERT INTO lease_unit (lease_id, rental_unit_id, valid_from, valid_to) VALUES
  (9831, 9811, '2020-01-01', NULL), (9831, 9812, '2020-01-01', NULL),
  (9832, 9813, '2020-01-01', '2025-10-31'),
  (9833, 9814, '2020-01-01', '2025-09-30');

-- Lease-end alerts (F-64) at reference date 01.01.2026; the 90-day window ends on 01.04.2026.
-- Fixed IDs in the 95xx-97xx range so the data can't clash with other test data.

INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE VALUES
  (9501, 'Alerthaus A', 'Teststraße', '10', '42651', 'Solingen', TRUE),
  (9502, 'Alerthaus B', 'Teststraße', '11', '42651', 'Solingen', TRUE),
  (9503, 'Verkauftes Alerthaus', 'Teststraße', '12', '42651', 'Solingen', FALSE);

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9701, 9501, 'A1', 'APARTMENT', 60), (9702, 9501, 'SP1', 'PARKING_SPACE', NULL),
  (9703, 9501, 'A2', 'APARTMENT', 60), (9704, 9501, 'A3', 'APARTMENT', 60),
  (9705, 9501, 'A4', 'APARTMENT', 60), (9706, 9501, 'A5', 'APARTMENT', 60),
  (9707, 9501, 'A6', 'APARTMENT', 60), (9708, 9502, 'B1', 'APARTMENT', 70),
  (9709, 9503, 'C1', 'APARTMENT', 80);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, termination_received_on, terminated_by, draft)
OVERRIDING SYSTEM VALUE VALUES
  (9601, 'V-A-90', 'RESIDENTIAL', '2024-04-02', '2026-04-01', NULL, NULL, FALSE),
  (9602, 'V-A-91', 'RESIDENTIAL', '2024-04-03', '2026-04-02', NULL, NULL, FALSE),
  (9603, 'V-A-ENDED', 'RESIDENTIAL', '2020-01-01', '2025-12-31', NULL, NULL, FALSE),
  (9604, 'V-A-OPEN', 'RESIDENTIAL', '2020-01-01', NULL, NULL, NULL, FALSE),
  (9605, 'V-A-TODAY', 'RESIDENTIAL', '2020-01-01', '2026-01-01', NULL, NULL, FALSE),
  (9606, 'V-A-DRAFT', 'RESIDENTIAL', '2025-12-01', '2026-02-01', NULL, NULL, TRUE),
  (9607, 'V-B-TERM', 'RESIDENTIAL', '2019-01-01', '2026-03-31', '2025-12-02', 'TENANT', FALSE),
  (9608, 'V-C-SOLD', 'RESIDENTIAL', '2019-01-01', '2026-02-28', NULL, NULL, FALSE),
  -- Unit given back before the lease end: the alert still comes, with the unit held last.
  (9609, 'V-A-EARLY', 'RESIDENTIAL', '2019-01-01', '2026-03-15', NULL, NULL, FALSE);

-- Anonymized lease (F-82) ending in the window: no alert.
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft, anonymized_on) OVERRIDING SYSTEM VALUE
VALUES (9610, 'V-A-ANON', 'RESIDENTIAL', '2019-01-01', '2026-02-15', FALSE, '2025-12-15');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9710, 9501, 'A7', 'APARTMENT', 60), (9711, 9501, 'SP2', 'PARKING_SPACE', NULL),
  (9712, 9501, 'A8', 'APARTMENT', 60);

INSERT INTO lease_unit (lease_id, rental_unit_id, valid_from, valid_to) VALUES
  (9601, 9702, '2024-04-02', NULL), (9601, 9701, '2024-04-02', NULL),
  (9602, 9703, '2024-04-03', NULL), (9603, 9704, '2020-01-01', '2025-12-31'),
  (9604, 9705, '2020-01-01', NULL), (9605, 9706, '2020-01-01', '2026-01-01'),
  (9606, 9707, '2025-12-01', NULL), (9607, 9708, '2019-01-01', NULL),
  (9608, 9709, '2019-01-01', NULL),
  (9609, 9711, '2019-01-01', '2025-06-30'), (9609, 9710, '2019-01-01', '2025-12-31'),
  (9610, 9712, '2019-01-01', NULL);

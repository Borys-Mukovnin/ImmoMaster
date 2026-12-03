-- Release and reopen (F-46, F-25, BR-08, T-14, T-28). One property with one lease from 01.01.2025 and a
-- second lease that is settled in one calculation only. Fixed IDs 93xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9301, 'Freigabehaus', 'Teststraße', '93', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (9311, 9301, 'F1', 'APARTMENT', 60),
       (9312, 9301, 'F2', 'APARTMENT', 40);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (9321, 'V-F-1', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
       (9322, 'V-F-2', 'RESIDENTIAL', '2025-01-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES
  (9321, 9311, 1, '2025-01-01'),
  (9322, 9312, 1, '2025-01-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (9331, 9321, '2025-01-01', 1, 'NEW_LEASE'),
       (9332, 9322, '2025-01-01', 1, 'NEW_LEASE');

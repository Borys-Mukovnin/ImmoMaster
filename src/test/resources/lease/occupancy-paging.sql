-- Occupancy list paging and sorting (#274, F-03, spec 3.5). Fixed IDs in the 49xx/50xx range, which no
-- other fixture uses. Reference date in the tests: 01.03.2026. 30 units of property 4901:
-- P_01..P_29 (without P_10/P_20) apartments (area 31..59), P_10/P_20/P_30 garages without a living area.
-- P_07, P_14, P_21, P_28 and P_30 have no lease; P_30 is blocked -> 4 frei, 1 gesperrt.
-- P_03 is terminated (received 15.01.2026, ends 30.06.2026); the other 24 leases are rented.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (4901, 'Seitenhaus', 'Testweg', '7', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area)
OVERRIDING SYSTEM VALUE
SELECT 4910 + n, 4901, 'P_' || lpad(n::text, 2, '0'),
       CASE WHEN n % 10 = 0 THEN 'GARAGE' ELSE 'APARTMENT' END,
       CASE WHEN n % 10 = 0 THEN NULL ELSE 30 + n END
FROM generate_series(1, 30) AS n;

INSERT INTO person (id, first_name, last_name)
OVERRIDING SYSTEM VALUE
SELECT 4960 + n, 'Mieter', 'Nummer ' || lpad(n::text, 2, '0')
FROM generate_series(1, 30) AS n;

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)
OVERRIDING SYSTEM VALUE
SELECT 5000 + n, 'V-PG-' || lpad(n::text, 2, '0'), 'RESIDENTIAL', DATE '2025-01-01', NULL, FALSE
FROM generate_series(1, 30) AS n
WHERE n % 7 <> 0 AND n <> 30;

UPDATE lease
SET end_date = DATE '2026-06-30', termination_received_on = DATE '2026-01-15', terminated_by = 'TENANT'
WHERE id = 5003;

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to)
OVERRIDING SYSTEM VALUE
SELECT 5050 + n, 5000 + n, 4910 + n, 1, DATE '2025-01-01',
       CASE WHEN n = 3 THEN DATE '2026-06-30' ELSE NULL END
FROM generate_series(1, 30) AS n
WHERE n % 7 <> 0 AND n <> 30;

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to)
SELECT 5000 + n, 4960 + n, 'MAIN_TENANT', DATE '2025-01-01',
       CASE WHEN n = 3 THEN DATE '2026-06-30' ELSE NULL END
FROM generate_series(1, 30) AS n
WHERE n % 7 <> 0 AND n <> 30;

INSERT INTO unit_block (rental_unit_id, valid_from, valid_to, reason) VALUES
  (4940, '2026-02-01', '2026-04-30', 'Wasserschaden');

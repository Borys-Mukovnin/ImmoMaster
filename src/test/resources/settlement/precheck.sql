-- Pre-check (F-41). Property 9401 has one apartment let for 2025 and a cost item without invoices
-- (warning); property 9402 has a cost item with the FEST key (error). Cost data comes from the test's
-- InMemoryCostService. Fixed IDs 94xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (9401, 'Prüfhaus', 'Teststraße', '94', '42651', 'Solingen'),
       (9402, 'Fehlerhaus', 'Teststraße', '95', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (9411, 9401, 'P1', 'APARTMENT', 70),
       (9412, 9402, 'E1', 'APARTMENT', 50);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (9421, 'V-P-1', 'RESIDENTIAL', '2025-01-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES
  (9421, 9411, 1, '2025-01-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (9431, 9421, '2025-01-01', 2, 'NEW_LEASE');

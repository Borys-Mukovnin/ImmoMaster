-- Settlement booking (F-25, F-43, T-14). Lease from 01.01.2025 with an operating-cost prepayment of
-- 100 per month (VZ_SOLL 2025 = 1,200). Fixed IDs 83xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (8301, 'Abrechnungshaus', 'Teststraße', '70', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (8311, 8301, 'S1', 'APARTMENT', 60);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (8321, 'V-S-T14', 'RESIDENTIAL', '2025-01-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (8321, 8311, 1, '2025-01-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (8331, 8321, '2025-01-01', 1, 'NEW_LEASE');
INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (8331, 'PREPAYMENT_OPERATING', 100);

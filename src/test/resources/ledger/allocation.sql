-- Allocation (F-22, T-20). Lease from 01.10.2025: base rent 500, prepayment 150. Fixed IDs 81xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (8101, 'Verrechnungshaus', 'Teststraße', '50', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (8111, 8101, 'T20', 'APARTMENT', 60);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (8121, 'V-A-T20', 'RESIDENTIAL', '2025-10-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (8121, 8111, 1, '2025-10-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (8131, 8121, '2025-10-01', 1, 'NEW_LEASE');
INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (8131, 'BASE_RENT', 500), (8131, 'PREPAYMENT_OPERATING', 150);

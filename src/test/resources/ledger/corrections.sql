-- Corrections (F-11, F-20). Lease from 01.09.2025: base rent 360, prepayment 130. Fixed IDs 82xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (8201, 'Korrekturhaus', 'Teststraße', '60', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (8211, 8201, 'K1', 'APARTMENT', 60);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (8221, 'V-K-T17', 'RESIDENTIAL', '2025-09-01', NULL, FALSE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (8221, 8211, 1, '2025-09-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (8231, 8221, '2025-09-01', 1, 'NEW_LEASE');
INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (8231, 'BASE_RENT', 360), (8231, 'PREPAYMENT_OPERATING', 130);

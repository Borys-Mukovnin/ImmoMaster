-- Account statement (F-23, T-20). Lease from 01.10.2025: base rent 500, prepayment 150; two parties.
-- Fixed IDs 85xx; rolled back.
INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE
VALUES (8501, 'Kontohaus', 'Teststraße', '85', '42651', 'Solingen');
INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE
VALUES (8511, 8501, 'KA1', 'APARTMENT', 60);
INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE
VALUES (8521, 'V-KA-01', 'RESIDENTIAL', '2025-10-01', NULL, FALSE),
       (8522, 'V-KA-DRAFT', 'RESIDENTIAL', '2025-10-01', NULL, TRUE);
INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (8521, 8511, 1, '2025-10-01');
INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason) OVERRIDING SYSTEM VALUE
VALUES (8531, 8521, '2025-10-01', 2, 'NEW_LEASE');
INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES
  (8531, 'BASE_RENT', 500), (8531, 'PREPAYMENT_OPERATING', 150);
INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8541, 'Kim', 'Kontomieter'), (8542, 'Alex', 'Mitmieter');
INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8521, 8541, 'MAIN_TENANT', '2025-10-01', NULL),
  (8521, 8542, 'CO_TENANT', '2025-10-01', NULL);

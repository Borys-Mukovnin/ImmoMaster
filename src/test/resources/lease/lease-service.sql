-- LeaseService read API (#10). Fixed IDs in the 98xx range so the data can't clash with other test data.
-- Lease V-L-RENT (property 9801) has a rent change on 16.03.2025 (household 2 -> 3) and half a garage given back on 30.06.2025.
-- V-L-OLD's lease unit was stored open-ended although the lease ended on 31.12.2024.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (9801, 'Leasehaus', 'Teststraße', '20', '42651', 'Solingen'),
  (9802, 'Anderes Haus', 'Teststraße', '21', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (9811, 9801, 'EG', 'APARTMENT', 70), (9812, 9801, 'G1', 'GARAGE', NULL),
  (9813, 9802, 'OG', 'APARTMENT', 60);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (9821, NULL, 'Leasemieter A'), (9822, NULL, 'Leasemieter B');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (9831, 'V-L-RENT', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (9832, 'V-L-DRAFT', 'RESIDENTIAL', '2025-02-01', NULL, TRUE),
  (9833, 'V-L-OLD', 'RESIDENTIAL', '2024-01-01', '2024-12-31', FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (9851, 9831, 9811, 1, '2025-01-01', NULL),
  (9852, 9831, 9812, 0.5, '2025-01-01', '2025-06-30'),
  (9853, 9832, 9813, 1, '2025-02-01', NULL),
  (9854, 9833, 9813, 1, '2024-01-01', NULL);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (9831, 9821, 'MAIN_TENANT', '2025-01-01', NULL),
  (9831, 9822, 'CO_TENANT', '2025-01-01', '2025-03-31'),
  (9832, 9821, 'MAIN_TENANT', '2025-02-01', NULL),
  (9833, 9821, 'MAIN_TENANT', '2024-01-01', '2024-12-31');

INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (9841, 9831, '2025-01-01', '2025-03-15', 2, 'NEW_LEASE'),
  (9842, 9831, '2025-03-16', NULL, 3, 'RENT_CHANGE'),
  (9843, 9832, '2025-02-01', NULL, 1, 'NEW_LEASE'),
  (9844, 9833, '2024-01-01', NULL, 1, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, lease_unit_id, component_type, monthly_amount) VALUES
  (9841, NULL, 'BASE_RENT', 500), (9841, NULL, 'PREPAYMENT_OPERATING', 100),
  (9841, 9852, 'ADDITIONAL_RENT', 40),
  (9842, NULL, 'BASE_RENT', 520), (9842, NULL, 'PREPAYMENT_OPERATING', 110),
  (9842, 9852, 'ADDITIONAL_RENT', 40),
  (9843, NULL, 'BASE_RENT', 999), (9844, NULL, 'BASE_RENT', 300);

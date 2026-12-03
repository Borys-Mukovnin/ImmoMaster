-- DepositService (#33, F-14, BR-05, T-22). Fixed IDs in the 77xx range so the data can't clash with other test data.
-- 7731: residential lease from 01.01.2025, base rent 500 € (T-22), raised to 550 € from 01.07.2025.
-- Additional rent and prepayments of 7731 don't count toward the limit.
-- 7732: garage lease, base rent 60 €. 7733: draft. 7734: residential lease that already has a deposit.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (7701, 'Kautionshaus', 'Teststraße', '77', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (7711, 7701, 'W1', 'APARTMENT', 60), (7712, 7701, 'GA_1', 'GARAGE', NULL),
  (7713, 7701, 'W2', 'APARTMENT', 50), (7714, 7701, 'W3', 'APARTMENT', 70);

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (7731, 'V-2025-771', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (7732, 'V-2025-772', 'GARAGE_PARKING', '2025-01-01', NULL, FALSE),
  (7733, 'V-2025-773', 'RESIDENTIAL', '2025-01-01', NULL, TRUE),
  (7734, 'V-2025-774', 'RESIDENTIAL', '2025-01-01', NULL, FALSE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (7751, 7731, 7711, 1, '2025-01-01', NULL), (7752, 7732, 7712, 1, '2025-01-01', NULL),
  (7753, 7733, 7713, 1, '2025-01-01', NULL), (7754, 7734, 7714, 1, '2025-01-01', NULL);

INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (7761, 7731, '2025-01-01', '2025-06-30', 1, 'NEW_LEASE'),
  (7762, 7731, '2025-07-01', NULL, 1, 'RENT_INCREASE'),
  (7763, 7732, '2025-01-01', NULL, 0, 'NEW_LEASE'),
  (7764, 7733, '2025-01-01', NULL, 1, 'NEW_LEASE'),
  (7765, 7734, '2025-01-01', NULL, 2, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, lease_unit_id, component_type, monthly_amount) VALUES
  (7761, NULL, 'BASE_RENT', 500), (7761, NULL, 'PREPAYMENT_OPERATING', 150),
  (7761, 7751, 'ADDITIONAL_RENT', 40), (7762, NULL, 'BASE_RENT', 550),
  (7763, NULL, 'BASE_RENT', 60), (7764, NULL, 'BASE_RENT', 400), (7765, NULL, 'BASE_RENT', 700);

INSERT INTO deposit (id, lease_id, deposit_type, amount) OVERRIDING SYSTEM VALUE VALUES
  (7771, 7734, 'CASH', 2100);
INSERT INTO deposit_payment (deposit_id, received_on, amount) VALUES
  (7771, '2025-01-01', 700), (7771, '2025-02-01', 700);

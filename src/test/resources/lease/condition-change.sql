-- ConditionChangeService (#30, F-11). Fixed IDs in the 84xx range so the data can't clash with other test data.
-- Property 8401 with apartment W12 (60 m²) and garage GA_12.
-- 8431: Mieter12 (T-17), from 01.01.2025, base rent 360 €, garage additional rent 40 €, prepayments 150 + 90 €.
-- 8432: lease with a later period already in place (01.01.2025 – 30.06.2025, then from 01.07.2025).
-- 8433: draft. 8455: Mieter12's parking space SP_12, rented only until 30.06.2025.

INSERT INTO property (id, name, street, house_number, postal_code, city) OVERRIDING SYSTEM VALUE VALUES
  (8401, 'Konditionshaus', 'Teststraße', '50', '42651', 'Solingen');

INSERT INTO rental_unit (id, property_id, code, unit_type, living_area) OVERRIDING SYSTEM VALUE VALUES
  (8411, 8401, 'W12', 'APARTMENT', 60), (8412, 8401, 'GA_12', 'GARAGE', NULL),
  (8413, 8401, 'W13', 'APARTMENT', 75), (8414, 8401, 'W14', 'APARTMENT', 50),
  (8415, 8401, 'SP_12', 'PARKING_SPACE', NULL);

INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE VALUES
  (8421, 'Mia', 'Mieter12');

INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (8431, 'V-2025-412', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8432, 'V-2025-413', 'RESIDENTIAL', '2025-01-01', NULL, FALSE),
  (8433, 'V-2025-414', 'RESIDENTIAL', '2025-01-01', NULL, TRUE);

INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to) OVERRIDING SYSTEM VALUE VALUES
  (8451, 8431, 8411, 1, '2025-01-01', NULL), (8452, 8431, 8412, 1, '2025-01-01', NULL),
  (8453, 8432, 8413, 1, '2025-01-01', NULL), (8454, 8433, 8414, 1, '2025-01-01', NULL),
  (8455, 8431, 8415, 1, '2025-01-01', '2025-06-30');

INSERT INTO condition_period (id, lease_id, valid_from, valid_to, household_size, change_reason)
OVERRIDING SYSTEM VALUE VALUES
  (8461, 8431, '2025-01-01', NULL, 2, 'NEW_LEASE'),
  (8462, 8432, '2025-01-01', '2025-06-30', 1, 'NEW_LEASE'),
  (8463, 8432, '2025-07-01', NULL, 1, 'RENT_INCREASE'),
  (8464, 8433, '2025-01-01', NULL, 1, 'NEW_LEASE');

INSERT INTO rent_component (condition_period_id, lease_unit_id, component_type, monthly_amount) VALUES
  (8461, NULL, 'BASE_RENT', 360), (8461, 8452, 'ADDITIONAL_RENT', 40),
  (8461, NULL, 'PREPAYMENT_OPERATING', 150), (8461, NULL, 'PREPAYMENT_HEATING', 90),
  (8462, NULL, 'BASE_RENT', 500), (8462, NULL, 'PREPAYMENT_OPERATING', 100),
  (8463, NULL, 'BASE_RENT', 550), (8463, NULL, 'PREPAYMENT_OPERATING', 100),
  (8464, NULL, 'BASE_RENT', 400);

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to) VALUES
  (8431, 8421, 'MAIN_TENANT', '2025-01-01', NULL);

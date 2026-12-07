-- T-30 performance fixture: one property with 50 parties for the settlement year 2025 (synthetic data).
-- The property itself (code <prefix>-PERF, encrypted IBAN) is created by the test through the PropertyService.
-- The test replaces every {{PREFIX}} token with its own random three-character prefix, so every test method
-- gets its own property, leases and persons. The script runs in one transaction and is committed as a whole.
-- IDs are generated; rows are found by code or number.
-- NOT a spec-conformant dataset: it inserts directly into the tables of other modules (rental_unit, person,
-- lease, charge, payment, cost_item, ...) and so bypasses their checks (BR-02, BR-04, BR-09, F-16). Only the
-- measured path (pre-check, calculation run, letters) goes through the real services.
--   Units: 50 apartments W01..W50 (45..94 m2), 20 parking spaces S01..S20, 5 garages G01..G05.
--   Leases {{PREFIX}}-01..{{PREFIX}}-50: {{PREFIX}}-n on Wn for n <= 46; {{PREFIX}}-47 on W47 until 30.06.2025, then W47 is vacant
--   in July and {{PREFIX}}-48 moves in on 01.08.2025; {{PREFIX}}-49 on W48, {{PREFIX}}-50 on W49; W50 is vacant all year.
--   {{PREFIX}}-01..{{PREFIX}}-20 also rent S01..S20, {{PREFIX}}-21..{{PREFIX}}-25 also rent G01..G05.
--   Every fifth lease changes its household size on 01.04.2025 (condition change).
--   17 cost items (one per BetrKV number, keys NHN/MSE/AWE/PNZ/AGT, 4-6 are heating items) with 43 invoices,
--   fuel deliveries and stock readings, CO2 costs, WVZ values for every user, monthly prepayments with
--   payments (every seventh lease misses its December payments, so some parties owe money).

INSERT INTO rental_unit (property_id, code, unit_type, living_area)
SELECT p.id, 'W' || lpad(n::text, 2, '0'), 'APARTMENT', 45 + (n * 7) % 50
FROM property p CROSS JOIN generate_series(1, 50) AS n
WHERE p.code = '{{PREFIX}}-PERF';

INSERT INTO rental_unit (property_id, code, unit_type)
SELECT p.id, 'S' || lpad(n::text, 2, '0'), 'PARKING_SPACE'
FROM property p CROSS JOIN generate_series(1, 20) AS n
WHERE p.code = '{{PREFIX}}-PERF';

INSERT INTO rental_unit (property_id, code, unit_type)
SELECT p.id, 'G' || lpad(n::text, 2, '0'), 'GARAGE'
FROM property p CROSS JOIN generate_series(1, 5) AS n
WHERE p.code = '{{PREFIX}}-PERF';

INSERT INTO lease (lease_number, lease_type, start_date, end_date, draft)
SELECT '{{PREFIX}}-' || lpad(n::text, 2, '0'), 'RESIDENTIAL',
       CASE WHEN n = 48 THEN DATE '2025-08-01' ELSE DATE '2020-01-01' END,
       CASE WHEN n = 47 THEN DATE '2025-06-30' END,
       FALSE
FROM generate_series(1, 50) AS n;

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to)
SELECT l.id, u.id, 1, l.start_date, l.end_date
FROM generate_series(1, 50) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0')
JOIN rental_unit u
  ON u.code = 'W' || lpad((CASE WHEN n <= 47 THEN n WHEN n = 48 THEN 47 ELSE n - 1 END)::text, 2, '0')
JOIN property p ON p.id = u.property_id AND p.code = '{{PREFIX}}-PERF';

INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)
SELECT l.id, u.id, 1, l.start_date
FROM generate_series(1, 25) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0')
JOIN rental_unit u
  ON u.code = CASE WHEN n <= 20 THEN 'S' || lpad(n::text, 2, '0') ELSE 'G' || lpad((n - 20)::text, 2, '0') END
JOIN property p ON p.id = u.property_id AND p.code = '{{PREFIX}}-PERF';

INSERT INTO condition_period (lease_id, valid_from, valid_to, household_size, change_reason)
SELECT l.id, l.start_date,
       CASE WHEN n % 5 = 0 THEN DATE '2025-03-31' ELSE l.end_date END,
       1 + n % 4, 'OTHER'
FROM generate_series(1, 50) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0');

INSERT INTO condition_period (lease_id, valid_from, household_size, change_reason)
SELECT l.id, DATE '2025-04-01', 2 + n % 4, 'HOUSEHOLD_SIZE'
FROM generate_series(1, 50) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0')
WHERE n % 5 = 0;

INSERT INTO person (salutation, first_name, last_name, street, house_number, postal_code, city)
SELECT CASE WHEN n % 2 = 0 THEN 'Frau' ELSE 'Herr' END, '{{PREFIX}}', 'Leistung' || n,
       'Teststraße', '30', '42651', 'Solingen'
FROM generate_series(1, 50) AS n;

INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)
SELECT l.id, pe.id, 'MAIN_TENANT', l.start_date
FROM generate_series(1, 50) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0')
JOIN person pe ON pe.last_name = 'Leistung' || n AND pe.first_name = '{{PREFIX}}';

INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)
SELECT p.id, 2025, ct.id, ak.id, 'Position ' || n
FROM property p
CROSS JOIN generate_series(1, 17) AS n
JOIN cost_type ct ON ct.betrkv_number = n
JOIN allocation_key ak
  ON ak.code = (ARRAY ['NHN', 'MSE', 'MSE', 'NHN', 'NHN', 'NHN', 'AWE', 'PNZ', 'NHN', 'NHN', 'AWE', 'AGT',
                       'NHN', 'NHN', 'AWE', 'PNZ', 'NHN'])[n]
WHERE p.code = '{{PREFIX}}-PERF';

-- odd BetrKV numbers get 3 invoices (four months each), even ones 2 (half a year each): 43 invoices
INSERT INTO invoice (cost_item_id, invoice_date, invoice_number, service_from, service_to, amount)
SELECT ci.id, s.service_to, 'R-' || ct.betrkv_number || '-' || k, s.service_from, s.service_to,
       ROUND(300 + ct.betrkv_number * 41.37 + k * 17.5, 2)
FROM cost_item ci
JOIN property p ON p.id = ci.property_id AND p.code = '{{PREFIX}}-PERF'
JOIN cost_type ct ON ct.id = ci.cost_type_id
CROSS JOIN LATERAL (SELECT 2 + ct.betrkv_number % 2 AS m) c
CROSS JOIN LATERAL generate_series(1, c.m) AS k
CROSS JOIN LATERAL (SELECT make_date(2025, 1 + (k - 1) * (12 / c.m), 1) AS service_from) f
CROSS JOIN LATERAL (
  SELECT (f.service_from + make_interval(months => 12 / c.m) - INTERVAL '1 day')::date AS service_to,
         f.service_from) s;

INSERT INTO degree_day_factor (valid_from_year, month, per_mille)
VALUES (2020, 1, 170), (2020, 2, 150), (2020, 3, 130), (2020, 4, 80), (2020, 5, 40), (2020, 6, 13.33),
       (2020, 7, 13.33), (2020, 8, 13.34), (2020, 9, 30), (2020, 10, 80), (2020, 11, 120), (2020, 12, 160)
ON CONFLICT DO NOTHING;

INSERT INTO fuel_stock_reading (property_id, reading_date, quantity, stock_value)
SELECT id, DATE '2024-12-31', 6000, 5400.00 FROM property WHERE code = '{{PREFIX}}-PERF';
INSERT INTO fuel_stock_reading (property_id, reading_date, quantity)
SELECT id, DATE '2025-12-31', 5000 FROM property WHERE code = '{{PREFIX}}-PERF';
INSERT INTO fuel_delivery (property_id, delivery_date, supplier, quantity, unit, amount)
SELECT p.id, d.delivery_date, 'Brennstoffhandel Test', d.quantity, 'l', d.amount
FROM property p
CROSS JOIN (VALUES (DATE '2025-03-10', 15000, 14250.00), (DATE '2025-10-20', 12000, 12360.00))
  AS d (delivery_date, quantity, amount)
WHERE p.code = '{{PREFIX}}-PERF';

INSERT INTO co2_cost (property_id, year, amount, emissions_kg)
SELECT id, 2025, 2400.00, 75000 FROM property WHERE code = '{{PREFIX}}-PERF';

-- WVZ values: one per lease unit (secondary units 0), one per vacancy (W47 in July, W50 all year)
INSERT INTO consumption_reading (property_id, year, allocation_key_id, rental_unit_id, lease_unit_id,
                                 reading_value)
SELECT u.property_id, 2025, ak.id, u.id, lu.id,
       CASE WHEN u.unit_type = 'APARTMENT' THEN 800 + (lu.id % 37) * 25 ELSE 0 END
FROM lease_unit lu
JOIN rental_unit u ON u.id = lu.rental_unit_id
JOIN property p ON p.id = u.property_id AND p.code = '{{PREFIX}}-PERF'
CROSS JOIN allocation_key ak
WHERE ak.code = 'WVZ';

INSERT INTO consumption_reading (property_id, year, allocation_key_id, rental_unit_id, reading_value)
SELECT u.property_id, 2025, ak.id, u.id, CASE WHEN u.code = 'W47' THEN 40 ELSE 0 END
FROM rental_unit u
JOIN property p ON p.id = u.property_id AND p.code = '{{PREFIX}}-PERF'
CROSS JOIN allocation_key ak
WHERE ak.code = 'WVZ' AND u.code IN ('W47', 'W50');

-- monthly prepayments for operating and heating costs in the months of the lease
INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)
SELECT l.id, g.month::date, g.month::date + 2, t.charge_type,
       CASE t.charge_type WHEN 'PREPAYMENT_OPERATING' THEN 150 + n * 3 ELSE 90 END, 'MONTHLY'
FROM generate_series(1, 50) AS n
JOIN lease l ON l.lease_number = '{{PREFIX}}-' || lpad(n::text, 2, '0')
CROSS JOIN generate_series(DATE '2025-01-01', DATE '2025-12-01', INTERVAL '1 month') AS g (month)
CROSS JOIN (VALUES ('PREPAYMENT_OPERATING'), ('PREPAYMENT_HEATING')) AS t (charge_type)
WHERE g.month >= date_trunc('month', l.start_date) AND (l.end_date IS NULL OR g.month <= l.end_date);

WITH paid AS (
  INSERT INTO payment (lease_id, payment_date, amount, remittance_info)
  SELECT c.lease_id, c.due_date, c.amount, '{{PREFIX}} charge ' || c.id
  FROM charge c
  JOIN lease l ON l.id = c.lease_id
  WHERE l.lease_number LIKE '{{PREFIX}}-%'
    AND NOT (c.month = DATE '2025-12-01' AND split_part(l.lease_number, '-', 2)::int % 7 = 0)
  RETURNING id, amount, remittance_info)
INSERT INTO payment_allocation (payment_id, charge_id, amount)
SELECT id, split_part(remittance_info, ' charge ', 2)::bigint, amount FROM paid;

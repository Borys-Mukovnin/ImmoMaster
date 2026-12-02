-- Synthetic invoices for the cashflow report (F-62): two active properties and a deactivated one,
-- invoices at month and year boundaries, a credit note, and an invoice of a 2025 cost item dated in 2026.
-- Fixed IDs >= 9500 so the data can't clash with other test data.

INSERT INTO property (id, name, street, house_number, postal_code, city, active) OVERRIDING SYSTEM VALUE VALUES
  (9501, 'Cashflow Nord', 'Teststraße', '1', '42651', 'Solingen', TRUE),
  (9502, 'Cashflow Süd', 'Teststraße', '2', '42651', 'Solingen', TRUE),
  (9503, 'Cashflow verkauft', 'Teststraße', '3', '42651', 'Solingen', FALSE);

INSERT INTO cost_item (id, property_id, year, cost_type_id, allocation_key_id, name) OVERRIDING SYSTEM VALUE
VALUES
  (9601, 9501, 2026, (SELECT id FROM cost_type WHERE betrkv_number = 2),
   (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser Nord'),
  (9602, 9502, 2026, (SELECT id FROM cost_type WHERE betrkv_number = 2),
   (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser Süd'),
  (9603, 9503, 2026, (SELECT id FROM cost_type WHERE betrkv_number = 2),
   (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser verkauft'),
  (9604, 9501, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 13),
   (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Versicherung Nord 2025');

INSERT INTO invoice (cost_item_id, invoice_date, service_from, service_to, amount) VALUES
  (9601, '2025-12-31', '2025-12-01', '2025-12-31', 999.00),  -- previous year
  (9601, '2026-01-31', '2026-01-01', '2026-01-31', 100.10),  -- last day of January
  (9601, '2026-02-01', '2026-01-01', '2026-01-31', 200.20),  -- first day of February
  (9601, '2026-02-15', '2026-01-01', '2026-01-31', -50.05),  -- credit note
  (9601, '2027-01-01', '2026-12-01', '2026-12-31', 888.00),  -- next year
  (9604, '2026-01-10', '2025-01-01', '2025-12-31', 10.00),   -- 2025 cost item, paid in 2026
  (9602, '2026-02-28', '2026-02-01', '2026-02-28', 300.00),
  (9603, '2026-03-01', '2026-03-01', '2026-03-31', 400.00);  -- deactivated property

-- Alerts for unassigned payments and deletion runs (F-64, F-21, 3.7).
-- Fixed IDs in the 99xx range so the data can't clash with other test data.

INSERT INTO lease (id, lease_number, lease_type, start_date, draft) OVERRIDING SYSTEM VALUE VALUES
  (9901, 'V-P-1', 'RESIDENTIAL', '2020-01-01', FALSE);

INSERT INTO payment (id, lease_id, payment_date, amount, payer_iban, remittance_info) OVERRIDING SYSTEM VALUE VALUES
  -- Assigned: never an alert.
  (9911, 9901, '2026-02-01', 650.00, NULL, 'Miete Februar V-P-1'),
  -- Unassigned, in date order 05.02. / 10.02. / 20.02.
  (9912, NULL, '2026-02-05', 625.00, 'not-shown-ciphertext', '  Miete   '),
  (9913, NULL, '2026-02-10', 30.50, NULL, NULL),
  (9914, NULL, '2026-02-20', 1219.50, NULL, 'Überweisung');

INSERT INTO deletion_run (id, detected_at, status, affected_count) OVERRIDING SYSTEM VALUE VALUES
  -- 00:30 German time on 01.03. is still 28.02. in UTC: counts from 01.03.
  (9921, '2026-02-28 23:30:00+00', 'PROPOSED', 3),
  (9922, '2026-03-05 08:00:00+01', 'PROPOSED', 1),
  -- A proposal without records has nothing to confirm: no alert.
  (9926, '2026-03-06 08:00:00+01', 'PROPOSED', 0),
  (9923, '2026-01-01 08:00:00+01', 'CONFIRMED', 2),
  (9924, '2025-12-01 08:00:00+01', 'EXECUTED', 2),
  (9925, '2025-11-01 08:00:00+01', 'CANCELLED', 2);

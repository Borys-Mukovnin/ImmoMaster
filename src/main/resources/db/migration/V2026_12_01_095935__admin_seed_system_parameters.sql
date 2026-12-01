-- Module: admin
-- Seed default system parameters (F-84) with the values decided in the spec. All are editable by the admin.
-- No initial user is seeded here: creating the first admin account belongs to B-6 (security) and must not
-- put a password hash into Git.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

INSERT INTO system_parameter (param_key, param_value, description, created_by) VALUES
  ('ledger.allocation-order',
   'PREPAYMENT_OPERATING,PREPAYMENT_HEATING,PREPAYMENT_UTILITIES,ADDITIONAL_RENT,BASE_RENT',
   'E-03: Tilgungsreihenfolge innerhalb eines Monats (älteste fällige Sollstellung zuerst)', 'system'),
  ('reporting.arrears-notice-days', '5',
   'E-23: Hinweis, wenn Rückstand > 0 nach Fälligkeit + n Tagen', 'system'),
  ('reporting.arrears-warning-monthly-rents', '1',
   'E-23: Warnung ab Rückstand >= n Monatsmieten (Warmmiete)', 'system'),
  ('settlement.deadline-months', '12',
   'E-21: Abrechnungsfrist nach Ende des Abrechnungszeitraums (§ 556 Abs. 3 BGB)', 'system'),
  ('settlement.deadline-warning-months', '3',
   'E-21: Warnung n Monate vor Fristablauf', 'system'),
  ('lease.deposit-max-net-base-rents', '3',
   'E-22: Warnung, wenn die Kaution n Nettokaltmieten übersteigt (§ 551 BGB)', 'system'),
  ('admin.retention.person-months', '24',
   '3.7: Anonymisierung ehemaliger Mieter n Monate nach Vertragsende bzw. Freigabe der letzten Abrechnung', 'system'),
  ('admin.retention.documents-years', '10',
   '3.7: Aufbewahrung von Abrechnungen, Kontoauszügen und Belegen', 'system'),
  ('admin.retention.audit-log-months', '12',
   '3.7: Aufbewahrung des Audit-Logs', 'system'),
  ('admin.retention.user-months', '12',
   '3.7: Löschung deaktivierter Benutzerkonten nach n Monaten', 'system'),
  ('document.rent-cap-percent', '20',
   'Kappungsgrenze für Mieterhöhungen in 3 Jahren in % (Mieterhöhung R3; 15 in Gebieten mit Absenkung)', 'system'),
  ('costs.co2-tiers',
   '0:0,12:10,17:20,22:30,27:40,32:50,37:60,42:70,47:80,52:95',
   'R-09: CO2-Stufenmodell, je Eintrag Untergrenze kg CO2/m²·a : Vermieteranteil in %', 'system');

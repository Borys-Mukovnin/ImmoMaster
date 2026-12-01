-- Module: costs
-- Seed reference data: BetrKV § 2 cost types 1-17 and the allocation keys NHN, MSE, PNZ, AWE, AGT, WVZ, FEST
-- (spec 2.1.5 R-05, glossary 8). Names are German because they appear in the UI and in letters.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

INSERT INTO cost_type (betrkv_number, name, allocatable, heating, created_by) VALUES
  (1,  'Laufende öffentliche Lasten des Grundstücks (Grundsteuer)', TRUE, FALSE, 'system'),
  (2,  'Wasserversorgung', TRUE, FALSE, 'system'),
  (3,  'Entwässerung', TRUE, FALSE, 'system'),
  (4,  'Heizung (Betrieb der zentralen Heizungsanlage)', TRUE, TRUE, 'system'),
  (5,  'Warmwasserversorgung', TRUE, TRUE, 'system'),
  (6,  'Verbundene Heizungs- und Warmwasserversorgungsanlagen', TRUE, TRUE, 'system'),
  (7,  'Personen- oder Lastenaufzug', TRUE, FALSE, 'system'),
  (8,  'Straßenreinigung und Müllbeseitigung', TRUE, FALSE, 'system'),
  (9,  'Gebäudereinigung und Ungezieferbekämpfung', TRUE, FALSE, 'system'),
  (10, 'Gartenpflege', TRUE, FALSE, 'system'),
  (11, 'Beleuchtung', TRUE, FALSE, 'system'),
  (12, 'Schornsteinreinigung', TRUE, FALSE, 'system'),
  (13, 'Sach- und Haftpflichtversicherung', TRUE, FALSE, 'system'),
  (14, 'Hauswart', TRUE, FALSE, 'system'),
  (15, 'Gemeinschafts-Antennenanlage / Breitbandnetz', TRUE, FALSE, 'system'),
  (16, 'Einrichtungen für die Wäschepflege', TRUE, FALSE, 'system'),
  (17, 'Sonstige Betriebskosten', TRUE, FALSE, 'system');

INSERT INTO allocation_key (code, name, allocation_method, description, created_by) VALUES
  ('NHN',  'Wohnfläche', 'NHN', 'Umlage nach Wohnfläche × Nutzungstage', 'system'),
  ('MSE',  'Mischschlüssel Fläche/Personen', 'MSE', 'Je angefangene 15 m² eine Einheit plus Personen im Haushalt, × Nutzungstage', 'system'),
  ('PNZ',  'Personen nach Nutzungszeit', 'PNZ', 'Umlage nach Personen im Haushalt × Nutzungstage', 'system'),
  ('AWE',  'Anzahl Wohneinheiten', 'AWE', 'Umlage nach Anteil × Nutzungstage, nur Wohnungen', 'system'),
  ('AGT',  'Anteilig nach Gradtagen', 'AGT', 'Umlage nach Wohnfläche × Gradtage des Nutzungszeitraums', 'system'),
  ('WVZ',  'Wärmeverbrauchszähler', 'WVZ', 'Umlage nach Verbrauchseinheiten laut Messdienst', 'system'),
  ('FEST', 'Fester Betrag', 'FEST', 'Fester Betrag je Vertragsposition', 'system');

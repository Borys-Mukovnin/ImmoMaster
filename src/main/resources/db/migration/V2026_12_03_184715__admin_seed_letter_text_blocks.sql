-- Module: admin
-- Default texts of the settlement letter (F-84, F-45). All are editable by the admin (E-19).
-- The using module replaces placeholders in curly braces; the description names the allowed ones.
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

INSERT INTO text_block (block_key, content, description, created_by) VALUES
  ('settlement.letter.subject',
   'Betriebskostenabrechnung {Jahr} – {Objektanschrift}, {Einheit}',
   'Abrechnungsschreiben: Betreff (E-19). Platzhalter: {Jahr}, {Objektanschrift}, {Einheit}', 'system'),
  ('settlement.letter.intro',
   'anbei erhalten Sie die Abrechnung der Betriebskosten für den Zeitraum {Zeitraum}. Die Aufteilung auf die einzelnen Kostenpositionen finden Sie auf der folgenden Seite.',
   'Abrechnungsschreiben: Einleitung nach der Anrede, beginnt deshalb klein. Platzhalter: {Zeitraum}, {Jahr}, {Objektanschrift}, {Einheit}', 'system'),
  ('settlement.letter.result-credit',
   'Das Ergebnis Ihrer Abrechnung: Guthaben {Betrag}. Wir überweisen Ihnen den Betrag in den nächsten Tagen. Falls sich Ihre Bankverbindung geändert hat, teilen Sie uns das bitte kurzfristig mit.',
   'Abrechnungsschreiben: Ergebnis bei einem Guthaben. Platzhalter: {Betrag}', 'system'),
  ('settlement.letter.result-amount-due',
   'Das Ergebnis Ihrer Abrechnung: Nachzahlung {Betrag}. Bitte überweisen Sie den Betrag auf das folgende Konto: IBAN {IBAN}, BIC {BIC}. Geben Sie als Verwendungszweck bitte die Vertragsnummer {Vertragsnummer} an.',
   'Abrechnungsschreiben: Ergebnis bei einer Nachzahlung. Platzhalter: {Betrag}, {IBAN}, {BIC}, {Vertragsnummer}', 'system'),
  ('settlement.letter.result-balanced',
   'Ihre Vorauszahlungen decken Ihren Kostenanteil genau. Es ergibt sich weder ein Guthaben noch eine Nachzahlung.',
   'Abrechnungsschreiben: Ergebnis bei 0,00 €. Keine Platzhalter', 'system'),
  ('settlement.letter.closing',
   'Die Belege zur Abrechnung können Sie nach Absprache bei uns einsehen. Bei Fragen sprechen Sie uns bitte an.',
   'Abrechnungsschreiben: Schlusstext vor der Grußformel. Keine Platzhalter', 'system');

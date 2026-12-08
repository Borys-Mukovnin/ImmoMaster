# ImmoMaster: Datenbankdokumentation

ER-Modell und Tabellenbeschreibung (Pflichtenheft 6.1, Datenmodell 2.3). Zielgruppe: Entwicklung und Administration.
Beschrieben ist das Schema, das die Flyway-Skripte in `src/main/resources/db/migration/` erzeugen (Stand 08.12.2026).

## 1. Überblick

PostgreSQL 17 mit der Erweiterung `btree_gist`. 35 Tabellen und 27 Historientabellen (`_aud`).

| Modul | Inhalt | Tabellen |
|---|---|---|
| `masterdata` | Stammdaten | `property`, `rental_unit`, `unit_block`, `person` |
| `lease` | Mietverträge | `lease`, `lease_unit`, `lease_party`, `condition_period`, `rent_component`, `deposit`, `deposit_payment` |
| `ledger` | Mietkonto | `charge`, `payment`, `payment_allocation`, `settlement_booking` |
| `costs` | Kosten, Heizung und Verbrauch | `cost_type`, `allocation_key`, `cost_item`, `invoice`, `fuel_delivery`, `fuel_stock_reading`, `co2_cost`, `consumption_reading`, `degree_day_factor` |
| `settlement` | Betriebskostenabrechnung | `settlement_period`, `party_settlement`, `settlement_line` |
| `admin` | Administration | `app_user`, `audit_log`, `system_parameter`, `text_block`, `deletion_run`, `deletion_postponement`, `revinfo` |
| `common` | Technik | `event_publication` |

## 2. Regeln für alle Tabellen

- **Primärschlüssel** `id`, von der Datenbank vergeben (Ausnahmen: `revinfo.rev`, `event_publication.id`).
- **Standardspalten:** `created_at`, `created_by`, `modified_at`, `modified_by` (wer wann geändert hat) und `version` (gleichzeitige Änderungen werden abgewiesen, F-85). Sie stehen unten nicht in jeder Tabelle; einzelne Protokolltabellen haben nur einen Teil davon.
- **Geld** ist `NUMERIC(14,2)`, Zwischenwerte der Abrechnung `NUMERIC(24,10)`. Gerundet wird erst bei Ausgabe und Buchung (R-12, R-14).
- **IBANs** (`person.iban`, `payment.payer_iban`, `property.bank_account_iban`) sind mit AES-256-GCM verschlüsselt. Ohne den Schlüssel aus der `.env` sind sie nicht lesbar (siehe [Betriebshandbuch](../betrieb/betriebshandbuch.md)).
- **Module** greifen im Programm nur über IDs aufeinander zu; die Fremdschlüssel sichern die Bezüge trotzdem in der Datenbank.
- **Überschneidungen** verhindert die Datenbank selbst: Konditionsstände eines Vertrags, und Vollbelegungen (`share = 1`) derselben Einheit. Die Summe der Teilanteile (höchstens 1 je Einheit und Tag, BR-03) prüft die Anwendung.

## 3. ER-Modell

Die Diagramme zeigen die Fremdschlüssel (`||` Pflichtbezug, `|o` optionaler Bezug, `o{` beliebig viele). Die Spalten stehen in Abschnitt 4.

### 3.1 Stammdaten, Mietvertrag und Mietkonto

```mermaid
erDiagram
  lease ||--o{ charge : "lease_id"
  lease ||--o{ condition_period : "lease_id"
  lease ||--o{ deposit : "lease_id"
  deposit ||--o{ deposit_payment : "deposit_id"
  lease ||--o{ lease_party : "lease_id"
  person ||--o{ lease_party : "person_id"
  lease ||--o{ lease_unit : "lease_id"
  rental_unit ||--o{ lease_unit : "rental_unit_id"
  lease |o--o{ payment : "lease_id"
  charge ||--o{ payment_allocation : "charge_id"
  payment ||--o{ payment_allocation : "payment_id"
  property ||--o{ rental_unit : "property_id"
  condition_period ||--o{ rent_component : "condition_period_id"
  lease_unit |o--o{ rent_component : "lease_unit_id"
  lease ||--o{ settlement_booking : "lease_id"
  rental_unit ||--o{ unit_block : "rental_unit_id"
```

### 3.2 Kosten, Heizung und Abrechnung

```mermaid
erDiagram
  property ||--o{ co2_cost : "property_id"
  allocation_key ||--o{ consumption_reading : "allocation_key_id"
  lease_unit |o--o{ consumption_reading : "lease_unit_id"
  property ||--o{ consumption_reading : "property_id"
  rental_unit ||--o{ consumption_reading : "rental_unit_id"
  allocation_key ||--o{ cost_item : "allocation_key_id"
  cost_type ||--o{ cost_item : "cost_type_id"
  property ||--o{ cost_item : "property_id"
  property ||--o{ fuel_delivery : "property_id"
  property ||--o{ fuel_stock_reading : "property_id"
  cost_item ||--o{ invoice : "cost_item_id"
  lease ||--o{ lease_unit : "lease_id"
  rental_unit ||--o{ lease_unit : "rental_unit_id"
  lease ||--o{ party_settlement : "lease_id"
  settlement_period ||--o{ party_settlement : "settlement_period_id"
  property ||--o{ rental_unit : "property_id"
  cost_item |o--o{ settlement_line : "cost_item_id"
  party_settlement ||--o{ settlement_line : "party_settlement_id"
  property ||--o{ settlement_period : "property_id"
```

### 3.3 Administration

Nur `audit_log.app_user_id` ist ein Fremdschlüssel (beim Löschen eines Kontos wird er geleert). Ohne Fremdschlüssel, also nur logisch verbunden, sind außerdem `deletion_postponement.person_id`, `charge.settlement_period_id` und `settlement_booking.settlement_period_id`.

## 4. Tabellen

### 4.1 Stammdaten (`masterdata`)

#### `property`

Liegenschaft (F-01) mit Absender, Bankverbindung für die Schreiben und Heizungsangaben. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `name` | VARCHAR(200) | ja | Bezeichnung |
| `street` | VARCHAR(200) | ja | Straße |
| `house_number` | VARCHAR(20) | ja | Hausnummer |
| `postal_code` | VARCHAR(10) | ja | Postleitzahl |
| `city` | VARCHAR(100) | ja | Ort |
| `landlord` | VARCHAR(300) |  | Vermieter |
| `sender` | VARCHAR(500) |  | Absender der Schreiben |
| `signatory` | VARCHAR(200) |  | Unterzeichner |
| `bank_account_iban` | TEXT |  | IBAN der Liegenschaft, verschlüsselt |
| `bank_account_bic` | VARCHAR(11) |  | BIC |
| `bank_name` | VARCHAR(200) |  | Name der Bank |
| `heating_type` | VARCHAR(100) |  | Heizungsart |
| `fuel_type` | VARCHAR(100) |  | Brennstoff |
| `heating_consumption_share` | NUMERIC(5,2) | ja | Verbrauchsanteil der Heizkosten in % (50–70) |
| `base_cost_allocation_key` | VARCHAR(10) | ja | Schlüssel der Grundkosten (NHN oder AGT) |
| `active` | BOOLEAN | ja | aktiv |
| `code` | VARCHAR(30) | ja | Kürzel |

#### `rental_unit`

Mieteinheit (F-02): Wohnung, Garage, Stellplatz, Lager oder sonstige Einheit einer Liegenschaft. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `code` | VARCHAR(30) | ja | Kürzel |
| `unit_type` | VARCHAR(20) | ja | Art der Einheit |
| `location` | VARCHAR(200) |  | Lage im Haus |
| `living_area` | NUMERIC(10,2) |  | Wohnfläche in m² (bei Wohnungen Pflicht) |
| `meter_numbers` | VARCHAR(500) |  | Zählernummern |
| `rentable_from` | DATE |  | vermietbar ab |
| `rentable_until` | DATE |  | vermietbar bis |

#### `unit_block`

Sperrzeit einer Mieteinheit, z. B. wegen Sanierung (F-02). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `rental_unit_id` | BIGINT | ja | Mieteinheit → `rental_unit` |
| `valid_from` | DATE | ja | gültig ab |
| `valid_to` | DATE |  | gültig bis (leer = offen) |
| `reason` | VARCHAR(500) | ja | Begründung |

#### `person`

Person (F-04): Mieter und Mitmieter mit Anschrift und Bankverbindung. Nach der Löschfrist anonymisiert (F-82). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `salutation` | VARCHAR(30) |  | Anrede |
| `title` | VARCHAR(50) |  | Titel |
| `first_name` | VARCHAR(100) |  | Vorname |
| `last_name` | VARCHAR(200) | ja | Nachname |
| `birth_date` | DATE |  | Geburtsdatum |
| `phone` | VARCHAR(50) |  | Telefon |
| `mobile` | VARCHAR(50) |  | Mobiltelefon |
| `email` | VARCHAR(254) |  | E-Mail |
| `street` | VARCHAR(200) |  | Straße |
| `house_number` | VARCHAR(20) |  | Hausnummer |
| `postal_code` | VARCHAR(10) |  | Postleitzahl |
| `city` | VARCHAR(100) |  | Ort |
| `iban` | TEXT |  | IBAN, verschlüsselt |
| `bic` | VARCHAR(11) |  | BIC |
| `direct_debit_mandate` | BOOLEAN | ja | SEPA-Lastschriftmandat liegt vor |
| `identity_verified_on` | DATE |  | Identität geprüft am |
| `identity_verified_by` | VARCHAR(100) |  | Identität geprüft von |
| `anonymized_on` | DATE |  | anonymisiert am |
| `person_number` | VARCHAR(30) | ja | Personennummer |

### 4.2 Mietverträge (`lease`)

#### `lease`

Mietvertrag (F-10, F-13). Entwürfe (`draft`) zählen in keiner Auswertung. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_number` | VARCHAR(30) | ja | Vertragsnummer, z. B. V-2025-014 |
| `lease_type` | VARCHAR(20) | ja | Wohnraum oder Garage/Stellplatz |
| `start_date` | DATE | ja | Vertragsbeginn |
| `end_date` | DATE |  | Vertragsende (leer = unbefristet) |
| `notice_period_months` | INTEGER | ja | Kündigungsfrist in Monaten |
| `termination_received_on` | DATE |  | Eingang der Kündigung |
| `terminated_by` | VARCHAR(20) |  | Wer gekündigt hat |
| `draft` | BOOLEAN | ja | Entwurf |
| `anonymized_on` | DATE |  | anonymisiert am |
| `remark` | VARCHAR(1000) |  | Bemerkung |

#### `lease_unit`

Vertragsposition: welche Einheit ein Vertrag wann und mit welchem Anteil nutzt (F-16). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `rental_unit_id` | BIGINT | ja | Mieteinheit → `rental_unit` |
| `share` | NUMERIC(5,4) | ja | Anteil an der Einheit (0 bis 1) |
| `valid_from` | DATE | ja | gültig ab |
| `valid_to` | DATE |  | gültig bis (leer = offen) |

#### `lease_party`

Vertragspartei: Haupt- oder Mitmieter mit Gültigkeit (F-12). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `person_id` | BIGINT | ja | Person → `person` |
| `party_role` | VARCHAR(20) | ja | Rolle im Vertrag |
| `valid_from` | DATE | ja | gültig ab |
| `valid_to` | DATE |  | gültig bis (leer = offen) |

#### `condition_period`

Konditionsstand (F-11): gültig ab/bis, Personen im Haushalt, Änderungsgrund. Zeiträume eines Vertrags überschneiden sich nicht. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `valid_from` | DATE | ja | gültig ab |
| `valid_to` | DATE |  | gültig bis (leer = offen) |
| `household_size` | INTEGER | ja | Personen im Haushalt |
| `change_reason` | VARCHAR(30) | ja | Änderungsgrund |

#### `rent_component`

Bestandteil eines Konditionsstands: Kaltmiete, Zusatzmiete oder Vorauszahlung je Monat. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `condition_period_id` | BIGINT | ja | Konditionsstand → `condition_period` |
| `lease_unit_id` | BIGINT |  | Vertragsposition → `lease_unit` |
| `component_type` | VARCHAR(30) | ja | Art des Bestandteils |
| `monthly_amount` | NUMERIC(14,2) | ja | Betrag je Monat |

#### `deposit`

Kaution eines Vertrags (F-14) mit Rückzahlung und Verrechnung. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `deposit_type` | VARCHAR(20) | ja | Barkaution, Kautionskonto oder Bürgschaft |
| `amount` | NUMERIC(14,2) | ja | Betrag |
| `refund_date` | DATE |  | Rückzahlung am |
| `refund_amount` | NUMERIC(14,2) |  | Rückzahlungsbetrag |
| `offset_note` | VARCHAR(1000) |  | Verrechnung bei Rückzahlung |
| `excess_reason` | VARCHAR(500) |  | Begründung bei Überschreiten der Grenze (BR-05) |

#### `deposit_payment`

Eingegangene Zahlung oder Rate auf eine Kaution. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `deposit_id` | BIGINT | ja | Kaution → `deposit` |
| `received_on` | DATE | ja | eingegangen am |
| `amount` | NUMERIC(14,2) | ja | Betrag |

### 4.3 Mietkonto (`ledger`)

#### `charge`

Sollstellung (F-20): Forderung je Vertrag, Monat und Bestandteil, auch Abrechnungssalden und Korrekturen. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `month` | DATE | ja | Monat (immer der Erste) |
| `due_date` | DATE | ja | Fälligkeit |
| `charge_type` | VARCHAR(30) | ja | Forderungsart |
| `amount` | NUMERIC(14,2) | ja | Betrag |
| `origin` | VARCHAR(20) | ja | Herkunft: Monatslauf, Abrechnung oder Korrektur |
| `settlement_period_id` | BIGINT |  | Abrechnungszeitraum |
| `release_number` | INTEGER |  | Nummer der Freigabe |

#### `payment`

Zahlungseingang (F-21). Ohne Vertrag ist er noch offen und nicht zugeordnet. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT |  | Mietvertrag → `lease` |
| `payment_date` | DATE | ja | Zahlungsdatum |
| `amount` | NUMERIC(14,2) | ja | Betrag |
| `payer_iban` | TEXT |  | IBAN des Zahlers, verschlüsselt |
| `remittance_info` | VARCHAR(500) |  | Verwendungszweck |
| `source` | VARCHAR(20) | ja | Herkunft der Daten |
| `designation` | VARCHAR(30) |  | Tilgungsbestimmung des Zahlers |

#### `payment_allocation`

Verrechnung einer Zahlung auf Sollstellungen (F-22, § 366 BGB, E-03). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `payment_id` | BIGINT | ja | Zahlung → `payment` |
| `charge_id` | BIGINT | ja | Sollstellung → `charge` |
| `amount` | NUMERIC(14,2) | ja | Betrag |

#### `settlement_booking`

Ins Mietkonto gebuchter Saldo einer freigegebenen Abrechnung (F-25). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `settlement_period_id` | BIGINT | ja | Abrechnungszeitraum |
| `release_number` | INTEGER | ja | Nummer der Freigabe |
| `period_start` | DATE | ja | Beginn des Zeitraums |
| `period_end` | DATE | ja | Ende des Zeitraums |
| `balance` | NUMERIC(14,2) | ja | Saldo (> 0 Guthaben des Mieters, < 0 Nachzahlung, R-11) |
| `reversed` | BOOLEAN | ja | storniert |
| `booked_on` | DATE | ja | gebucht am |

### 4.4 Kosten, Heizung und Verbrauch (`costs`)

#### `cost_type`

Kostenart nach § 2 BetrKV (Nr. 1–17) oder eigene Kostenart (F-30). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `betrkv_number` | SMALLINT |  | Nummer in § 2 BetrKV (leer bei eigener Kostenart) |
| `name` | VARCHAR(200) | ja | Bezeichnung |
| `allocatable` | BOOLEAN | ja | umlagefähig |
| `heating` | BOOLEAN | ja | zählt zu den Heizkosten |

#### `allocation_key`

Umlageschlüssel (F-32). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `code` | VARCHAR(10) | ja | Kürzel |
| `name` | VARCHAR(200) | ja | Bezeichnung |
| `allocation_method` | VARCHAR(10) | ja | Berechnungsmethode |
| `description` | VARCHAR(1000) |  | Beschreibung |

#### `cost_item`

Kostenposition einer Liegenschaft und eines Jahres mit Kostenart und Umlageschlüssel (F-31). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `year` | SMALLINT | ja | Jahr |
| `cost_type_id` | BIGINT | ja | Kostenart → `cost_type` |
| `allocation_key_id` | BIGINT | ja | Umlageschlüssel → `allocation_key` |
| `name` | VARCHAR(200) | ja | Bezeichnung |
| `cost_group` | VARCHAR(100) |  | Kostengruppe |
| `contractor` | VARCHAR(200) |  | Auftragnehmer |
| `reference` | VARCHAR(100) |  | Aktenzeichen / Referenz |
| `allocation_factor` | NUMERIC(12,6) | ja | Umlagefaktor |
| `ended` | BOOLEAN | ja | fällt künftig weg (wird nicht ins Folgejahr übernommen) |

#### `invoice`

Beleg zu einer Kostenposition mit Leistungszeitraum und Betrag (F-33). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `cost_item_id` | BIGINT | ja | Kostenposition → `cost_item` |
| `invoice_date` | DATE | ja | Rechnungsdatum |
| `invoice_number` | VARCHAR(100) |  | Rechnungsnummer |
| `service_from` | DATE | ja | Leistung von |
| `service_to` | DATE | ja | Leistung bis |
| `amount` | NUMERIC(14,2) | ja | Betrag |
| `file_path` | VARCHAR(500) |  | Ablageort der Belegdatei |

#### `fuel_delivery`

Brennstofflieferung (F-34). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `delivery_date` | DATE | ja | Lieferdatum |
| `supplier` | VARCHAR(200) |  | Lieferant |
| `quantity` | NUMERIC(14,3) | ja | Menge |
| `unit` | VARCHAR(20) | ja | Mengeneinheit |
| `amount` | NUMERIC(14,2) | ja | Betrag |

#### `fuel_stock_reading`

Brennstoffbestand zu einem Stichtag (F-34). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `reading_date` | DATE | ja | Stichtag |
| `quantity` | NUMERIC(14,3) | ja | Menge |
| `stock_value` | NUMERIC(14,2) |  | Wert des Bestands |
| `capacity` | NUMERIC(14,3) |  | Fassungsvermögen |
| `determination_method` | VARCHAR(30) |  | Art der Ermittlung |

#### `co2_cost`

CO2-Kosten und Emissionen je Liegenschaft und Jahr (F-35, R-09). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `year` | SMALLINT | ja | Jahr |
| `amount` | NUMERIC(14,2) | ja | Betrag |
| `emissions_kg` | NUMERIC(14,3) | ja | CO2-Ausstoß in kg |

#### `consumption_reading`

Verbrauchswert je Jahr, Schlüssel, Einheit und Vertragsposition (F-36). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `year` | SMALLINT | ja | Jahr |
| `allocation_key_id` | BIGINT | ja | Umlageschlüssel → `allocation_key` |
| `rental_unit_id` | BIGINT | ja | Mieteinheit → `rental_unit` |
| `lease_unit_id` | BIGINT |  | Vertragsposition → `lease_unit` |
| `reading_value` | NUMERIC(24,10) | ja | Verbrauchswert |
| `source` | VARCHAR(30) | ja | Herkunft der Daten |

#### `degree_day_factor`

Gradtagzahlen in Promille je Monat (R-05). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `valid_from_year` | SMALLINT | ja | gültig ab Jahr |
| `month` | SMALLINT | ja | Monat (immer der Erste) |
| `per_mille` | NUMERIC(8,3) | ja | Promillewert |

### 4.5 Betriebskostenabrechnung (`settlement`)

#### `settlement_period`

Abrechnungszeitraum je Liegenschaft und Jahr mit Status, Kontrollsummen sowie Heiz- und CO2-Aufteilung (F-40 bis F-46). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `property_id` | BIGINT | ja | Liegenschaft → `property` |
| `year` | SMALLINT | ja | Jahr |
| `period_start` | DATE | ja | Beginn des Zeitraums |
| `period_end` | DATE | ja | Ende des Zeitraums |
| `status` | VARCHAR(20) | ja | Status |
| `released_at` | TIMESTAMPTZ |  | freigegeben am |
| `released_by` | VARCHAR(100) |  | freigegeben von |
| `release_number` | INTEGER | ja | Nummer der Freigabe |
| `control_totals_passed` | BOOLEAN | ja | Kontrollsummen bestanden |
| `precheck_confirmed_warnings` | TEXT |  | bestätigte Warnungen der Vorprüfung |
| `precheck_confirmed_by` | VARCHAR(100) |  | bestätigt von |
| `precheck_confirmed_at` | TIMESTAMPTZ |  | bestätigt am |
| `tenant_cost_share` | NUMERIC(14,2) |  | Kostenanteil der Mieter |
| `vacancy_share` | NUMERIC(24,10) |  | Leerstandsanteil (Vermieter) |
| `prepayments_paid` | NUMERIC(14,2) |  | gezahlte Vorauszahlungen |
| `balance_total` | NUMERIC(14,2) |  | Gesamtsaldo (Vorzeichen wie bei `balance`) |
| `rounding_difference` | NUMERIC(24,10) |  | Rundungsdifferenz |
| `max_line_deviation` | NUMERIC(24,10) |  | größte Abweichung je Zeile |
| `unit_checks_passed` | INTEGER |  | bestandene Einheitenprüfungen |
| `unit_checks_total` | INTEGER |  | Einheitenprüfungen gesamt |
| `share_checks_passed` | INTEGER |  | bestandene Anteilsprüfungen |
| `share_checks_total` | INTEGER |  | Anteilsprüfungen gesamt |
| `control_problems` | VARCHAR(4000) |  | Meldungen der Kontrollrechnung |
| `co2_split_recorded` | BOOLEAN | ja | CO2-Aufteilung gespeichert |
| `co2_amount` | NUMERIC(14,2) |  | CO2-Kosten |
| `co2_emissions_kg` | NUMERIC(24,10) |  | CO2-Ausstoß in kg |
| `co2_specific_emissions` | NUMERIC(24,10) |  | CO2 in kg je m² und Jahr |
| `co2_landlord_share_percent` | NUMERIC(5,2) |  | Vermieteranteil am CO2 in % |
| `heating_split_recorded` | BOOLEAN | ja | Heizkostenaufteilung gespeichert |
| `heating_fuel_costs` | NUMERIC(24,10) |  | Brennstoffkosten |
| `heating_ancillary_costs` | NUMERIC(24,10) |  | Heiznebenkosten |
| `heating_consumption_share` | NUMERIC(5,2) |  | Verbrauchsanteil der Heizkosten in % (50–70) |
| `heating_base_cost_key` | VARCHAR(3) |  | Schlüssel der Grundkosten |

#### `party_settlement`

Ergebnis je Mietvertrag: Nutzungszeitraum, Kostenanteil, Vorauszahlungen, Saldo und Schreiben (F-44, F-45). Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `settlement_period_id` | BIGINT | ja | Abrechnungszeitraum → `settlement_period` |
| `lease_id` | BIGINT | ja | Mietvertrag → `lease` |
| `usage_from` | DATE | ja | Nutzung von |
| `usage_to` | DATE | ja | Nutzung bis |
| `usage_days` | INTEGER | ja | Nutzungstage |
| `cost_share` | NUMERIC(14,2) | ja | Kostenanteil |
| `prepayment_paid` | NUMERIC(14,2) | ja | gezahlte Vorauszahlungen |
| `prepayment_due` | NUMERIC(14,2) | ja | geschuldete Vorauszahlungen |
| `balance` | NUMERIC(14,2) | ja | Saldo (> 0 Guthaben des Mieters, < 0 Nachzahlung, R-11) |
| `pdf_path` | VARCHAR(500) |  | Ablageort des Schreibens |
| `letter_version` | INTEGER |  | Version des Schreibens |

#### `settlement_line`

Zeile einer Einzelabrechnung: Anteil an einer Kostenposition, an Heiz- oder CO2-Kosten. Mit Änderungshistorie.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `party_settlement_id` | BIGINT | ja | Einzelabrechnung → `party_settlement` |
| `cost_item_id` | BIGINT |  | Kostenposition → `cost_item` |
| `party_units` | NUMERIC(24,10) | ja | Einheiten der Partei |
| `total_units` | NUMERIC(24,10) | ja | Einheiten gesamt |
| `share_amount` | NUMERIC(24,10) | ja | Anteil in Euro (ungerundet) |
| `line_kind` | VARCHAR(20) | ja | Art der Zeile |
| `key_code` | VARCHAR(10) |  | Kürzel des Schlüssels |

### 4.6 Administration (`admin`)

#### `app_user`

Benutzerkonto mit Rolle (F-80).

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `login` | VARCHAR(100) | ja | Anmeldename |
| `password_hash` | VARCHAR(100) | ja | Passwort als BCrypt-Hash |
| `display_name` | VARCHAR(200) |  | Anzeigename |
| `role` | VARCHAR(20) | ja | Rolle |
| `active` | BOOLEAN | ja | aktiv |
| `failed_login_attempts` | INTEGER | ja | Fehlversuche |
| `locked_at` | TIMESTAMPTZ |  | gesperrt am |
| `deactivated_on` | DATE |  | deaktiviert am |

#### `audit_log`

Protokoll der Aktionen (F-81).

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `app_user_id` | BIGINT |  | Benutzerkonto → `app_user` |
| `occurred_at` | TIMESTAMPTZ | ja | Zeitpunkt |
| `action` | VARCHAR(50) | ja | Aktion |
| `object_type` | VARCHAR(100) |  | Art des Objekts |
| `object_id` | VARCHAR(100) |  | ID des Objekts |
| `details` | JSONB |  | weitere Angaben (JSON) |

#### `system_parameter`

Einstellbare Werte wie Tilgungsreihenfolge, Warnschwellen und Fristen (NF-14).

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `param_key` | VARCHAR(100) | ja | Schlüssel |
| `param_value` | TEXT | ja | Wert |
| `description` | VARCHAR(1000) |  | Beschreibung |

#### `text_block`

Textbausteine der Abrechnungsschreiben.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `block_key` | VARCHAR(100) | ja | Schlüssel |
| `content` | TEXT | ja | Text |
| `description` | VARCHAR(1000) |  | Beschreibung |

#### `deletion_run`

Lauf zur Anonymisierung ehemaliger Mieter (F-82).

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `detected_at` | TIMESTAMPTZ | ja | ermittelt am |
| `status` | VARCHAR(20) | ja | Status |
| `confirmed_at` | TIMESTAMPTZ |  | bestätigt am |
| `confirmed_by` | VARCHAR(100) |  | bestätigt von |
| `affected_count` | INTEGER | ja | Anzahl betroffener Personen |
| `details` | JSONB |  | weitere Angaben (JSON) |

#### `deletion_postponement`

Begründete Zurückstellung einer Person aus dem Löschlauf (F-82).

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `person_id` | BIGINT | ja | Person |
| `reason` | VARCHAR(500) | ja | Begründung |
| `follow_up_date` | DATE | ja | Wiedervorlage |

#### `revinfo`

Revisionen der Änderungshistorie (Hibernate Envers) mit Zeitpunkt und Benutzer.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `rev` | INTEGER | ja | Revisionsnummer |
| `revtstmp` | BIGINT |  | Zeitpunkt (Millisekunden seit 1970) |
| `username` | VARCHAR(100) |  | Benutzer |

### 4.7 Technik (`common`)

#### `event_publication`

Interne Ereigniswarteschlange von Spring Modulith, ohne fachliche Daten für Anwender.

| Spalte | Typ | Pflicht | Bedeutung |
|---|---|---|---|
| `id` | UUID | ja | ID des Ereignisses |
| `listener_id` | TEXT | ja | Empfänger |
| `event_type` | TEXT | ja | Ereignistyp |
| `serialized_event` | TEXT | ja | Ereignisinhalt |
| `publication_date` | TIMESTAMPTZ | ja | veröffentlicht am |
| `completion_date` | TIMESTAMPTZ |  | verarbeitet am |
| `status` | TEXT |  | Status |
| `completion_attempts` | INTEGER |  | Versuche |
| `last_resubmission_date` | TIMESTAMPTZ |  | letzte Wiederholung |

## 5. Änderungshistorie

Hibernate Envers schreibt bei jeder Änderung einer historisierten Tabelle eine Zeile in die zugehörige `_aud`-Tabelle: dieselben Spalten sowie `rev` (→ `revinfo`: Zeitpunkt und Benutzer) und `revtype` (0 angelegt, 1 geändert, 2 gelöscht).

Historisiert sind: `allocation_key`, `charge`, `co2_cost`, `condition_period`, `consumption_reading`, `cost_item`, `cost_type`, `degree_day_factor`, `deposit`, `deposit_payment`, `fuel_delivery`, `fuel_stock_reading`, `invoice`, `lease`, `lease_party`, `lease_unit`, `party_settlement`, `payment`, `payment_allocation`, `person`, `property`, `rent_component`, `rental_unit`, `settlement_booking`, `settlement_line`, `settlement_period`, `unit_block`.

## 6. Feste Wertelisten

| Spalte | Werte |
|---|---|
| `rental_unit.unit_type` | `APARTMENT` Wohnung, `GARAGE`, `PARKING_SPACE` Stellplatz, `STORAGE` Lager, `OTHER` |
| `lease.lease_type` | `RESIDENTIAL` Wohnraum, `GARAGE_PARKING` |
| `lease.terminated_by` | `TENANT` Mieter, `LANDLORD` Vermieter |
| `lease_party.party_role` | `MAIN_TENANT` Hauptmieter, `CO_TENANT` Mitmieter |
| `rent_component.component_type` | `BASE_RENT` Kaltmiete, `ADDITIONAL_RENT` Zusatzmiete, `PREPAYMENT_OPERATING` / `_HEATING` / `_UTILITIES` Vorauszahlungen Betriebskosten / Heizkosten / Versorgung |
| `charge.charge_type`, `payment.designation` | wie oben, zusätzlich `SETTLEMENT_BALANCE` Abrechnungssaldo |
| `charge.origin` | `MONTHLY`, `SETTLEMENT`, `CORRECTION` |
| `payment.source` | `MANUAL`, `CAMT` (Bankdatei, späteres Release) |
| `deposit.deposit_type` | `CASH`, `DEPOSIT_ACCOUNT`, `GUARANTEE` |
| `allocation_key.code` | `NHN` Wohnfläche, `MSE` Fläche/Personen, `PNZ` Personen, `AWE` Wohneinheiten, `AGT` Gradtage, `WVZ` Wärmezähler, `FEST` fester Betrag |
| `settlement_period.status` | `OPEN`, `CALCULATED`, `RELEASED`, `CLOSED` |
| `settlement_line.line_kind` | `COST_ITEM`, `HEATING_BASE`, `HEATING_CONSUMPTION`, `CO2_BASE`, `CO2_CONSUMPTION` |
| `app_user.role` | `ADMIN`, `CLERK` Sachbearbeitung, `MANAGEMENT` Geschäftsführung |
| `deletion_run.status` | `PROPOSED`, `CONFIRMED`, `EXECUTED`, `CANCELLED` |

## 7. Flyway

- Beim Start der Anwendung spielt Flyway alle noch fehlenden Skripte in der Reihenfolge ihres Zeitstempels ein.
- Dateiname: `V<JJJJ_MM_TT_HHMMSS>__<modul>_<beschreibung>.sql`; neue Datei mit `scripts/new-migration.sh <modul> <beschreibung>`.
- Vorhandene Skripte werden nie geändert, Änderungen kommen als neues Skript hinzu.
- Startdaten kommen ebenfalls aus Flyway: Kostenarten, Umlageschlüssel, Systemparameter und Textbausteine.

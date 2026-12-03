# Glossary: German spec term → English code name

The spec is German; code, DB, commits and docs are English ([decision](architecture/decisions/2026-11-30-english-code-names.md)).
This table is the **binding name mapping**: use these names for classes, fields, tables and enums, so that
four people and their agents produce the same names. **UI labels stay German** (spec 3.5).

Missing a term? Add it in a small `shared:` PR (or together with the first PR that needs it, if it is
only used inside your module) **before** using a new name widely.

Conventions: classes `PascalCase`, fields `camelCase`, tables/columns `snake_case` (singular table names,
e.g. `rental_unit`), enum constants `UPPER_SNAKE`. Defined spec abbreviations (NHN, MSE, PNZ, AWE, AGT,
WVZ, FEST, BetrKV …) **stay as they are**.

## Module names (Java packages)

| Spec package (2.1.3) | Code package | Meaning |
|---|---|---|
| `stammdaten` | `masterdata` | Properties, units, persons |
| `vertrag` | `lease` | Leases, condition periods, deposit, occupancy |
| `mietkonto` | `ledger` | Monthly charges, payments, allocation, balances |
| `kosten` | `costs` | Cost types, cost items, invoices, fuel, consumption, degree days |
| `abrechnung` | `settlement` | Settlement period, engine, release, letters |
| `bericht` | `reporting` | Dashboard, arrears, cashflow, alerts |
| `dokument` | `document` | PDF generation, templates, filing (R2/R3: rent increase, CRM) |
| `admin` | `admin` | Users, roles, audit, deletion run, import, parameters |
| `common` | `common` | Money, DateRange, validation, error handling, shared ports |

## masterdata

| German | Code | Notes |
|---|---|---|
| Liegenschaft | `Property` / `property` | |
| Liegenschaftskürzel | `code` | business key, unique ignoring case |
| Bezeichnung | `name` | |
| Anschrift | `address` (`Address` embeddable) | street, houseNumber, postalCode, city |
| Vermieter / Eigentümer | `landlord` / `owner` | |
| Absender / Unterzeichner | `sender` / `signatory` | for letters |
| Bankverbindung (Mietkonto) | `bankAccount` | IBAN, BIC, bank name |
| Heizungsart / Brennstoff | `heatingType` / `fuelType` | |
| Verbrauchsanteil Heizkosten (50–70 %) | `heatingConsumptionShare` | percent, CHECK 50–70 |
| Grundkostenschlüssel | `baseCostAllocationKey` | |
| Gesamtwohnfläche | `totalLivingArea` | derived, not stored |
| Mieteinheit | `RentalUnit` / `rental_unit` | |
| Kürzel | `code` | unique per property ignoring case; no `|`, `;`, `:` (CSV separators) |
| Typ (Wohnung, Garage, Stellplatz, Speicher/Keller, Sonstiges) | `UnitType` {`APARTMENT`, `GARAGE`, `PARKING_SPACE`, `STORAGE`, `OTHER`} | |
| Lage | `location` | |
| Wohnfläche | `livingArea` | m², required for apartments |
| Zählernummern | `meterNumbers` | |
| vermietbar ab / bis | `rentableFrom` / `rentableUntil` | |
| Sperrvermerk (mit Zeitraum) | `UnitBlock` (`period`, `reason`) | e.g. renovation |
| Person | `Person` / `person` | |
| Personennummer | `personNumber` | business key, unique ignoring case |
| Anrede / Titel | `salutation` / `title` | |
| Briefanrede / Anschriftenblock | `letterSalutation` / `addressBlock` | generated |
| Lastschriftmandat | `directDebitMandate` | boolean |
| Identität geprüft am/durch | `identityVerifiedOn` / `identityVerifiedBy` | |
| anonymisiert am | `anonymizedOn` | |
| Dienstleister / Versorger (R2) | `ServiceProvider` | |

## lease

| German | Code | Notes |
|---|---|---|
| Mietvertrag | `Lease` / `lease` | |
| Vertragsnummer | `leaseNumber` | generated, unique |
| Vertragsart (Wohnraum, Garage/Stellplatz) | `LeaseType` {`RESIDENTIAL`, `GARAGE_PARKING`} | |
| Beginn / Ende | `startDate` / `endDate` | `endDate == null` → open-ended |
| Kündigungsfrist (Monate) | `noticePeriodMonths` | |
| Kündigung / Kündigungszugang / Kündigender | `Termination` / `receivedOn` / `terminatedBy` (`TerminatingParty` {`TENANT`, `LANDLORD`}) | |
| Vertragspartei | `LeaseParty` / `lease_party` | |
| Hauptmieter / Mitmieter | `PartyRole` {`MAIN_TENANT`, `CO_TENANT`} | |
| Vertragsposition | `LeaseUnit` / `lease_unit` | links lease ↔ rental unit, `share` 0 < a ≤ 1 |
| Anteil | `share` | |
| Konditionsperiode | `ConditionPeriod` / `condition_period` | |
| Personen im Haushalt | `householdSize` | |
| Änderungsgrund | `changeReason` | |
| gültig ab / bis | `validFrom` / `validTo` | |
| Mietbestandteil | `RentComponent` / `rent_component` | |
| Kaltmiete / Nettokaltmiete | `BASE_RENT` / `netBaseRent` | |
| Zusatzmiete | `ADDITIONAL_RENT` | e.g. garage on a residential lease |
| Vorauszahlung Betriebskosten / Heizkosten / Hausstrom-Wasser | `PREPAYMENT_OPERATING`, `PREPAYMENT_HEATING`, `PREPAYMENT_UTILITIES` | `RentComponentType` |
| Warmmiete | `grossRent` | derived |
| Monatsbetrag | `monthlyAmount` | |
| Kaution | `Deposit` / `deposit` | |
| Kautionsart (Barkaution, Kautionskonto, Bürgschaft) | `DepositType` {`CASH`, `DEPOSIT_ACCOUNT`, `GUARANTEE`} | |
| Eingänge / Rückzahlung / Verrechnungsvermerk | `payments` / `refund` / `offsetNote` | |
| Belegung / Belegungsprüfung | `occupancy` / occupancy check | conflict → `OccupancyConflictException` |
| Leerstand | `vacancy` | derived, never stored (E-10) |
| Stichtag | `referenceDate` | |
| Vertragsstatus | `LeaseStatus` {`DRAFT`, `FUTURE`, `ACTIVE`, `TERMINATED`, `ENDED`, `ANONYMIZED`} | derived (2.3.3) |
| Einheitenstatus | `UnitStatus` {`RENTED`, `TERMINATED`, `VACANT`, `BLOCKED`} | derived at reference date (F-03) |
| Schlüsselübergabe (R2) | `KeyHandover` | |

## ledger

| German | Code | Notes |
|---|---|---|
| Mietkonto | module `ledger`, `RentAccount` (view per lease) | |
| Sollstellung | `Charge` / `charge` | monthly receivable |
| Monat / Fälligkeit / Art / Herkunft | `month` (`YearMonth`) / `dueDate` / `type` / `origin` | |
| Herkunft (Monatssoll, Abrechnung, Korrektur) | `ChargeOrigin` {`MONTHLY`, `SETTLEMENT`, `CORRECTION`} | |
| Zahlung | `Payment` / `payment` | |
| Zahler-IBAN / Verwendungszweck / Quelle | `payerIban` / `remittanceInfo` / `source` | |
| Verrechnung | `PaymentAllocation` / `payment_allocation` | part of a payment → a charge |
| Zahlungsbestimmung | `paymentDesignation` | manual allocation by tenant |
| Tilgungsreihenfolge | `allocationOrder` | system parameter (E-03) |
| SOLL / IST | `due` / `paid` | |
| Saldo / Rückstand | `balance` / `arrears` | |
| Guthaben / Nachzahlung | `credit` / `amountDue` | |
| Kontoauszug | `AccountStatement` | |
| Gutschrift / Forderung | `creditNote` / `receivable` | |

## costs

| German | Code | Notes |
|---|---|---|
| Kostenart | `CostType` / `cost_type` | BetrKV § 2 catalog no. 1–17 |
| umlagefähig / Heizkosten (Kennzeichen) | `allocatable` / `heating` | flags |
| Kostenposition | `CostItem` / `cost_item` | per property and settlement year |
| Kostengruppe | `costGroup` | |
| Vertragspartner / Referenz | `contractor` / `reference` | |
| Umlageschlüssel | `AllocationKey` / `allocation_key` | |
| Berechnungsart | `AllocationMethod` {`NHN`, `MSE`, `PNZ`, `AWE`, `AGT`, `WVZ`, `FEST`} | keep abbreviations |
| Umlagefaktor | `allocationFactor` | default 1.0 |
| Beleg | `Invoice` / `invoice` | |
| Leistungszeitraum | `servicePeriod` | `DateRange` |
| Brennstofflieferung | `FuelDelivery` / `fuel_delivery` | |
| Bestandsablesung / Stichtagsbestand | `FuelStockReading` / `fuel_stock_reading` | |
| Anfangs- / Endbestand | `openingStock` / `closingStock` | |
| Heizkosten / Heiznebenkosten | `heatingCosts` / `heatingAncillaryCosts` | |
| Grundkosten / Verbrauchskosten | `baseCosts` / `consumptionCosts` | |
| CO2-Kosten, Stufenmodell | `Co2Cost`, `co2TierModel` | |
| Mieteranteil / Vermieteranteil | `tenantShare` / `landlordShare` | |
| Verbrauchswert (WVZ) | `ConsumptionReading` / `consumption_reading` | per lease unit (or vacant unit) and period |
| Messdienst | `meteringService` | |
| Gradtagzahl / Gradtagtabelle | `DegreeDayFactor` / `degree_day_factor` | 12 per-mille values per year, sum = 1000 |

## settlement

| German | Code | Notes |
|---|---|---|
| (Betriebskosten-)Abrechnung | settlement | |
| Abrechnungsperiode | `SettlementPeriod` / `settlement_period` | unique (property, year) |
| Status OFFEN → BERECHNET → FREIGEGEBEN → ABGESCHLOSSEN | `SettlementStatus` {`OPEN`, `CALCULATED`, `RELEASED`, `CLOSED`} | |
| Freigabe / Wiederöffnen | `release` / `reopen` | |
| Abrechnungs-Engine | `SettlementEngine` | package `settlement.engine` (≥ 90 % coverage) |
| Vorprüfung / Checkliste | `Precheck` / `PrecheckResult` | errors block, warnings need confirmation |
| Nutzungsabschnitt | `UsageSegment` | |
| Schlüsseleinheiten / Gesamteinheiten | `keyUnits` / `totalUnits` | |
| Leerstandsanteil | `vacancyShare` | |
| Kontrollsumme | `controlTotal` | |
| Einzelabrechnung | `PartySettlement` / `party_settlement` | frozen values at release |
| Abrechnungsposition | `SettlementLine` / `settlement_line` | |
| (Miet-)Partei | `party` | |
| Prüfbericht | `VerificationReport` | PDF |
| Abrechnungsschreiben | `SettlementLetter` | PDF, DIN 5008 |
| Fristüberwachung | `deadlineMonitoring` | § 556 Abs. 3 BGB |
| Vorjahresvergleich (R2) / Plausibilitätsprüfung (R2) / Prognose (R3) | `yearOverYearComparison` / `plausibilityCheck` / `forecast` | |

## reporting

| German | Code |
|---|---|
| Dashboard | `Dashboard` |
| Mietrückstandsliste | `ArrearsList` |
| Cashflow-Bericht | `CashflowReport` |
| Alert (gestuft) | `Alert`, `AlertLevel` |
| Leerstandsquote | `vacancyRate` |
| Monats-Soll | `monthlyDue` |

## document

| German | Code |
|---|---|
| PDF-Erzeugung | `PdfRenderer` |
| Dokumentvorlage / Platzhalter (R2) | `DocumentTemplate` / `placeholder` |
| Ablage (R2) | `DocumentStore` |
| Wohnungsübergabeprotokoll / Wohnungsgeberbestätigung (R2) | `HandoverProtocol` / `LandlordConfirmation` |
| Mieterhöhung (R3) | `RentIncrease` |
| CRM-Eintrag (R3) | `CommunicationEntry` |

## admin

| German | Code | Notes |
|---|---|---|
| Benutzer | `AppUser` / `app_user` | not `User` (clashes with Spring Security) |
| Rolle: Administrator / Sachbearbeitung / Geschäftsführung | `Role` {`ADMIN`, `CLERK`, `MANAGEMENT`} | enum lives in `common.security` |
| Audit-Log | `AuditLog` / `audit_log` | |
| Löschkonzept / Löschlauf | data retention / `DeletionRun` | |
| Anonymisierung | `anonymization` | |
| CSV-Import / Probelauf / Fehlerprotokoll | `CsvImport` / `dryRun` / `ImportError` (row, column, cause) | |
| Systemparameter | `SystemParameter` / `system_parameter` | port `common.parameter.SystemParameters` |
| Textbaustein | `TextBlock` / `text_block` | port `common.text.TextBlocks` |

## common

| German | Code |
|---|---|
| Geldbetrag | `Money` (wraps `BigDecimal`) |
| Zeitraum | `DateRange` (inclusive start, inclusive or open end) |
| Validierung / Fehlerbehandlung | `validation` / `BusinessException`, global `@ControllerAdvice` |

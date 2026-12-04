# Module cards

One card per module: responsibility, **lead**, requirements (F-ID summary; the full wording is in
the spec chapter `docs/spec/02.1.4-funktionen-<module>.md`), owned tables, public API & events, allowed
dependencies.

**Lead** = owns the module: decides its API, answers questions about it, and reviews PRs touching it when
asked (review is optional). Anyone may *implement* issues in any module. Leads follow the spec's
"Schwerpunkte" (Verteiler und Rollen, PDF page 2).

**Team roster.** Agents identify their user by the GitHub login (`gh api user -q .login`), so keep the
GitHub column filled. Handles are also used in `.github/CODEOWNERS`.

| Person | GitHub | Focus (spec) | Lead of | Bootstrap (suggested) |
|---|---|---|---|---|
| Borys | `Borys-Mukovnin` | Mietkonto, Zahlungen, Berichte, Alerts · **architecture owner** | `ledger`, `reporting` | B-1, B-3 |
| Krischan | `Krisch2Frisch` | Abrechnungs-Engine, Heizkosten, Referenztests | `settlement`, `costs` | B-5 |
| Rawand | `rwdlol` | Datenmodell, Mietverträge, Sicherheit/Rollen | `lease`, `admin` (security, users, audit, deletion), baseline schema | B-4, B-6 (security) |
| Lukas | `LukH-MC` | Stammdaten-Oberfläche, PDF-Schreiben, CSV-Import | `masterdata`, `document`, `admin` import (F-83) & text blocks (F-84) | B-2, B-6 (layout) |
| all | | | `common` (changes only via `shared:` PR) | |

**Release 1 scope** (spec 1.5): F-01–F-04, F-10–F-14, F-16, F-20–F-23, F-25, F-30–F-37, F-40–F-47,
F-60–F-62, F-64, F-80–F-85. Everything else is R2/R3: don't implement it, just don't make it impossible.
If time runs short, the spec's fallback order applies (1.5): (1) cashflow without chart, (2) CSV import
replaced by SQL seed, (3) deletion run started manually, (4) alerts limited to arrears + settlement deadline.

---

## common (shared kernel)

- **Responsibility:** value objects `Money`, `DateRange`; validation helpers (IBAN check digit, …); error
  handling (`BusinessException`, global `@ControllerAdvice`, optimistic-lock message for F-85); `Role` enum;
  IBAN `AttributeConverter` (AES-256-GCM); ports `SettlementLock`, `SystemParameters`, `TextBlocks`;
  `AuditEvent` record.
- **Owns tables:** none.
- **Depends on:** nothing (Spring/JDK only).
- **Rules:** keep it small and stable. Everything here is a hotspot. No business logic of a specific module.

## masterdata (Stammdaten) · lead: Lukas

| ID | Requirement | Rel. |
|---|---|---|
| F-01 | Properties: create, edit, deactivate (delete only without dependent data); landlord, sender/signatory, bank account, heating type & fuel, heating consumption share 50–70 %, base-cost key; total living area derived from units | R1 |
| F-02 | Rental units per property: type, code (unique per property), location, living area (required for apartments), meter numbers, rentable from/until, block with period | R1 |
| F-03 | Occupancy & status overview per property at a reference date (rented/terminated/vacant/blocked, filters, search, lease history per unit). **Implemented in `lease`**, because it needs lease data ([decision](decisions/2026-11-30-cross-module-communication.md)) | R1 |
| F-04 | Persons: salutation, title, names, birth date, phone, mobile, e-mail, address, IBAN with check digit, BIC, direct-debit mandate, identity verified on/by; no ID-card number (E-12); letter salutation & address block generated | R1 |
| F-05 | Directory of service providers / utilities | R2 |

- **Owns tables:** `property`, `rental_unit`, `unit_block`, `person` (+ `_aud`).
- **Public API (initial):** `PropertyService`, `RentalUnitService`, `PersonService` (lookups by ID / business
  key, summaries as records), `PersonService.anonymize(personId)` (for admin F-82).
- **Events:** `PropertyChangedEvent`, `RentalUnitChangedEvent`.
- **Depends on:** `common`.

## lease (Verträge) · lead: Rawand

| ID | Requirement | Rel. |
|---|---|---|
| F-10 | Create lease: generated lease number, type, start, end (empty = open-ended), notice period, ≥ 1 party (jointly liable), ≥ 1 lease unit (share 0 < a ≤ 1), first condition period; occupancy check on save (F-16) | R1 |
| F-11 | Condition periods: every change of base rent, additional rent (per lease unit), prepayments (per type) or household size creates a new period "valid from"; the previous one ends the day before; derived values: rent per m², total prepayment, gross rent | R1 |
| F-12 | Change of parties (co-tenant joins/leaves, § 563 BGB) with valid from/to, without a new lease | R1 |
| F-13 | Terminate lease: record termination (received on, by whom); system proposes end date per § 573c Abs. 1 BGB (incl. extension for landlord termination after 5/8 years); status terminated → ended | R1 |
| F-14 | Deposit: type, amount, payments (also instalments), refund, offset note; warning above 3 net base rents (E-22) | R1 |
| F-15 | Key handover & deposit settlement at lease end | R2 |
| F-16 | Occupancy check: per unit and day the sum of shares of active lease units ≤ 1, otherwise saving is rejected with a hint to the conflicting lease; times without lease = vacancy (E-10) | R1 |
| F-03 | (from masterdata) occupancy & status overview at reference date | R1 |

- **Owns tables:** `lease`, `lease_party`, `lease_unit`, `condition_period`, `rent_component`, `deposit`,
  `deposit_payment` (+ `_aud`).
- **Public API (initial):** `LeaseService` (lease summaries, active leases of a property in a date range,
  parties, condition periods & rent components for a month: needed by ledger, costs, settlement),
  `OccupancyService` (usage segments per unit for the engine; status at reference date).
- **Events:** `LeaseChangedEvent(leaseId, propertyId, affectedFrom)`, `LeaseTerminatedEvent`.
- **Uses ports:** `SettlementLock` (reject retroactive changes inside released periods, F-46).
- **Depends on:** `common`, `masterdata`.

## ledger (Mietkonto) · lead: Borys

| ID | Requirement | Rel. |
|---|---|---|
| F-20 | Monthly charges per lease (scheduler on the 1st, due on the 3rd working day, § 556b BGB): one line each for base rent, additional rent and every prepayment type; pro rata by day when the lease starts/ends in the month (R-10) | R1 |
| F-21 | Record payments (date, amount, payer IBAN, remittance info) and assign to a lease; IBAN-based suggestion; unassignable payments stay "open" | R1 |
| F-22 | Allocate payments to charges per E-03 (prepayments first); overpayments carried forward as credit; manual payment designations possible | R1 |
| F-23 | Account statement per lease: due, paid, running balance, arrears per month and component; balances per property | R1 |
| F-24 | CAMT.053 bank import with assignment suggestions | R2 |
| F-25 | On settlement release, book the result into the ledger (amount due as receivable, credit as credit note). **Called by settlement** via `LedgerService` | R1 |
| F-26 | Prepayment adjustment proposal after settlement (§ 560 Abs. 4 BGB) | R2 |

- **Owns tables:** `charge`, `payment`, `payment_allocation` (+ `_aud`).
- **Public API (initial):** `LedgerService.prepaymentsFor(leaseId, DateRange)` (paid/due, F-43),
  `LedgerService.bookSettlementResult(...)` (F-25), `LedgerService.balances(...)`, `arrears(...)` (reporting).
- **Events:** `PaymentRecordedEvent`, `LedgerChangedEvent(leaseId, month)`.
- **Listens to:** `LeaseChangedEvent` (regenerate future/affected charges).
- **Uses ports:** `SystemParameters` (allocation order), `SettlementLock`.
- **Depends on:** `common`, `masterdata`, `lease`.

## costs (Kosten und Heizung) · lead: Krischan

| ID | Requirement | Rel. |
|---|---|---|
| F-30 | Cost type catalog, prefilled per § 2 BetrKV (no. 1–17), extensible; flags "allocatable" and "heating" | R1 |
| F-31 | Cost items per property and settlement year: cost type, name, contractor/reference, allocation key, allocation factor (default 1.0), cost group; add/end per year, copy from previous year | R1 |
| F-32 | Invoices per cost item: date, number/reference, service period, amount; settlement year per E-09; item amount = sum of invoices; 0-€ items possible | R1 |
| F-33 | Fuel (oil, pellets): deliveries and stock readings; consumption & cost via FIFO (R-08); closing stock carried over as opening stock | R1 |
| F-34 | Heating costs: fuel costs + heating ancillary costs, split into base and consumption costs per E-06 (R-07) | R1 |
| F-35 | CO2 costs (amount, emissions kg), split by tier model (R-09); tenant share allocated with heating costs, landlord share shown separately | R1 |
| F-36 | Consumption values (WVZ) per lease unit and period, entered manually (R2: CSV, S-05) | R1 |
| F-37 | Degree-day table: 12 per-mille values per validity year, sum must be 1000 | R1 |

- **Owns tables:** `cost_type`, `cost_item`, `invoice`, `allocation_key`, `fuel_delivery`,
  `fuel_stock_reading`, `co2_cost`, `consumption_reading`, `degree_day_factor` (+ `_aud` for financial ones).
- **Public API (initial):** `CostService` (cost items with amounts per property & year, heating cost split,
  CO2 split, consumption readings, degree days: inputs for the engine), `CashflowQuery` (expenses per month
  for reporting).
- **Events:** `CostDataChangedEvent(propertyId, year)`.
- **Uses ports:** `SettlementLock`, `SystemParameters` (CO2 tier table).
- **Depends on:** `common`, `masterdata`, `lease`.

## settlement (Abrechnung) · lead: Krischan

| ID | Requirement | Rel. |
|---|---|---|
| F-40 | Settlement period per property and year (default calendar year); status OPEN → CALCULATED → RELEASED → CLOSED | R1 |
| F-41 | Pre-check checklist: keys on all items, invoices present (0-€ confirmed), WVZ values for all users, fuel stock at reference date, degree-day table complete; errors block, warnings must be confirmed | R1 |
| F-42 | Calculation by the engine per 2.1.5: usage segments, key units, total units incl. vacancy, shares per cost item, vacancy share, control totals | R1 |
| F-43 | Prepayments per party from the ledger: paid (credited) and due (informative), balance per E-02 | R1 |
| F-44 | Result overview per property and individual settlement per party (figure 6, PDF p. 32), verification report as PDF | R1 |
| F-45 | Settlement letter as PDF (A4, DIN 5008), single or batch: p. 1 cover letter, p. 2 allocation table, key explanations, heating & CO2 statement. Rendering via `document.PdfRenderer` | R1 |
| F-46 | Release locks the period (invoices, consumption values, retroactive lease changes rejected; via `SettlementLock`); corrections only after admin reopens with reason; letters get a version number | R1 |
| F-47 | Deadline monitoring § 556 Abs. 3 BGB (E-21) with dashboard alert | R1 |
| F-48 | Year-over-year comparison per cost item | R2 |
| F-49 | Heating plausibility check | R2 |
| F-50 | Cost forecast for next year | R3 |

- **Owns tables:** `settlement_period`, `party_settlement`, `settlement_line` (+ `_aud`). Results are frozen
  at release (immutable).
- **Engine:** package `settlement.engine`, pure Java (no Spring, no DB), inputs/outputs as records, **≥ 90 %
  line coverage**, verified against the Excel reference 2025 (`src/test/resources/reference-2025/`, spec 3.8
  and 7.3). Rules and formulas R-01 … R-15 in [02.1.5-berechnungsregeln.md](../spec/02.1.5-berechnungsregeln.md);
  results screen: [figure 6](../spec/figures/fig-06-p32.png).
- **Public API (initial):** `SettlementService` (periods, status, open-deadline alerts for reporting).
- **Implements ports:** `SettlementLock`.
- **Listens to:** `LeaseChangedEvent`, `CostDataChangedEvent`, `LedgerChangedEvent` → CALCULATED back to OPEN.
- **Calls:** `LedgerService.prepaymentsFor`, `LedgerService.bookSettlementResult`, `PdfRenderer`.
- **Depends on:** `common`, `masterdata`, `lease`, `ledger`, `costs`, `document`.

## reporting (Berichte und Alerts) · lead: Borys

| ID | Requirement | Rel. |
|---|---|---|
| F-60 | Dashboard per property and total at a reference date: active leases, persons, rented area, vacancy rate (area & units), monthly due (base, additional, prepayments, gross), avg base rent per m², open alerts | R1 |
| F-61 | Arrears list per property and party with tiered alerts per E-23 | R1 |
| F-62 | Cashflow report: income (payments) and expenses (invoices) per month and property, yearly due vs paid; CSV export | R1 |
| F-64 | Further alerts: lease ends within 90 days, due deletions, incomplete settlement data | R1 |

- **Owns tables:** none planned (alerts are computed; add `alert_ack` only if acknowledgement is needed).
- **May use** read-only cross-table queries in `reporting.internal.query` (see overview §3).
- **Uses ports:** `SystemParameters` (alert thresholds).
- **Depends on:** `common`, `masterdata`, `lease`, `ledger`, `costs`, `settlement`.

## document (Dokumente) · lead: Lukas

| ID | Requirement | Rel. |
|---|---|---|
| (F-45) | **R1:** generic PDF rendering: Thymeleaf HTML → OpenHTMLtoPDF, A4/DIN 5008 base stylesheet, PDF/A-capable, storage in the PDF volume (`PdfRenderer`, `PdfStore`) | R1 |
| F-70 | Document templates with placeholders (lease, handover protocol, landlord confirmation, free letters) | R2 |
| F-71 | Document filing per lease/unit/property (PDF upload ≤ 20 MB) | R2 |
| F-72 | Rent increase per § 558 BGB | R3 |
| F-73 | CRM communication history | R3 |
| F-74 | Export of all lists CSV/XLSX, full export/restore | R3 |
| F-75 | E-mail sending of settlement letters | R3 |

- **Owns tables:** none in R1 (R2: `document_file`).
- **Public API (initial):** `PdfRenderer.render(templateName, model) → byte[]`, `PdfStore.save/load`.
- **Depends on:** `common`.

## admin (Administration) · leads: Rawand (security, users, audit, deletion), Lukas (import, parameters/text blocks)

| ID | Requirement | Rel. |
|---|---|---|
| F-80 | User & role management (E-13): personal accounts, password policy ≥ 12 chars, lock after 5 failed attempts, session timeout 30 min | R1 |
| F-81 | Audit log: logins, changes to person/lease/financial data (Envers history), releases, exports, deletions with user & timestamp | R1 |
| F-82 | Automated deletion concept (3.7): monthly detection of due records, proposal list, admin confirmation, anonymization, log; open periods untouched | R1 |
| F-83 | CSV import of properties, units, persons, leases (S-04, format in spec 5.1): dry run with error log (row, column, cause), import only if error-free, in one transaction | R1 |
| F-84 | System parameters & text blocks: allocation order, alert thresholds, retention periods, rent cap, CO2 tier table, letter text blocks | R1 |
| F-85 | Multi-user operation with optimistic locking: concurrent change → save rejected with a hint. **Cross-cutting:** `@Version` everywhere + handler in `common` | R1 |

- **Owns tables:** `app_user`, `audit_log`, `system_parameter`, `text_block`, `deletion_run`, `revinfo`.
- **Also owns:** Spring Security configuration (`admin.internal.security`), login page (`templates/admin/login.html`).
- **Implements ports:** `SystemParameters`, `TextBlocks`; listens to `AuditEvent`.
- **Calls:** masterdata/lease APIs (import, anonymization), `SettlementService` (deletion run skips open periods),
  `LedgerService` (deletion run checks that the account is balanced).
- **Depends on:** `common`, `masterdata`, `lease`, `ledger`, `settlement`.

---

## Roles & permissions (spec 3.3.1, enforced server-side)

| Area | ADMIN | CLERK | MANAGEMENT |
|---|---|---|---|
| Master data, leases, costs, consumption | edit | edit | read |
| Ledger, payments | edit | edit | read |
| IBAN in clear text | read/edit | read/edit | masked (`DE** … 1234`) |
| Calculate / release settlement | edit/release | edit/release | read |
| Reopen released period | yes | – | – |
| Reports, dashboard, alerts | read | read | read |
| CSV import, users, system parameters, text blocks | edit | – | – |
| Confirm deletion run, archive, audit log | edit/read | – | – |

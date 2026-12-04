# Reference data 2025 (spec 3.8, 7.3)

Input and expected values of the settlement year 2025 for the property Fachinformatikerstraße 31, taken from the
Excel reference "Fallbeispiel 2026 Mietsache Fachinformatiker31 v2" (KB 6.2), sheets "Wohnungen", "NK Übersicht"
and "Heizgradtagtabelle". Only numbers are copied. Parties keep the labels the spec already uses (Mieter4,
Mietgemeinschaft13, …); there are no names, addresses or bank details. IDs are synthetic.

Used by `de.immomaster.settlement.engine.ReferenceYear2025Test` (#96).

| File | Content |
|---|---|
| `units.csv` | 6 apartments (387 m²), 6 parking spaces, 2 garages, 1 storage room |
| `leases.csv`, `lease-units.csv`, `conditions.csv` | the 7 parties of 2025 with all their units and household sizes; Mieter4 rents half of garage L |
| `prepayments.csv` | prepayments 2025 per type; paid = due (7.3: IST = SOLL) |
| `consumption.csv` | WVZ heat meter values per lease unit (apartment) |
| `degree-days.csv` | degree-day table in per mille |
| `cost-items.csv` | the 19 positions VK-1 … SK-5 with key and amount. VK-5/VK-6 are the heating split, VK-7/VK-8 the CO2 split (0 € for wood pellets) |
| `heating.csv` | fuel costs (T-06), heating ancillary items, consumption share 70 %, base-cost key AGT (T-08) |
| `expected-parties.csv` | T-10: cost share, prepayments, balance per party |
| `expected-totals.csv` | T-02 total units, T-08 heating split, T-09 totals |
| `expected-shares.csv` | unrounded share and units per position and party from the Excel sheet (T-11 and the rest) |

Notes:

- Fuel costs are 2.175,55 € as in T-06. The FIFO valuation from the stock movements (T-06, T-07) is tested in
  the costs module (`FuelServiceTests`, `FifoValuationTest`); this test starts from its result.
- The Excel sheet keeps the unrounded closing stock value, so its heating
  shares differ from ours by less than 0,001 € per party.
- Persons count only on apartments in MSE and PNZ: see
  `docs/decisions/2026-12-04-settlement-persons-only-on-apartments.md`.

# CO2 costs: wood fuels, missing living area, tier table

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Krischan (costs lead)
- **Spec refs:** F-35, R-09, E-07, T-23

## Context
E-07 says wood pellets cause no CO2 costs under the BEHG (0 €), and T-23 wants these 0 € to be
shown in the letter. The fuel type of a property is free text in masterdata (F-01), so there is no
fixed value for "wood pellets". R-09 divides the emissions by the total living area, which can be 0
for a property with only commercial units or garages.

## Decision
- A fuel type that contains "holz", "pellet" or "hackschnitzel" (any case) is a **wood fuel**.
  The BEHG prices no solid biomass, so firewood and wood chips are treated like pellets.
- For a wood fuel the CO2 split is **always reported with 0 €**, even if no CO2 record exists, so
  the letter can show the line, as T-23 requires. Recorded emissions are kept for information; the
  landlord share is 0 % and the tier table is not needed.
- An **amount above 0 € recorded for a wood fuel is refused** with a German message (shown by the
  pre-check), not set to 0 € silently: a mixed fuel such as "Erdgas + Holz" would otherwise lose
  real CO2 costs. Fix the amount or the fuel type.
- Without a record and without a wood fuel there is **no** CO2 split (the property has no CO2 costs
  to allocate).
- Emissions of 0 kg give s = 0 and the lowest tier, without needing a living area. Emissions above 0
  on a property without living area are **refused** with a German message, which the pre-check
  shows (F-41). Only a wood fuel skips this, because its amount is 0 € anyway.
- The tier table comes from the system parameter `costs.co2-tiers`
  (`lowerBound:percent,…`, first bound 0, strictly ascending, 0–100 %). A missing or invalid
  table is refused with a German message, not read with a hard-coded fallback.
- s is cut off (RoundingMode.DOWN) at 10 decimal places before it is compared with the tier
  bounds, so rounding can never lift it into a higher tier.

## Consequences
- The settlement shows a CO2 line with 0 € for wood-fuel properties.
- If masterdata later gets a fixed list of fuel types, replace the keyword match with that list.

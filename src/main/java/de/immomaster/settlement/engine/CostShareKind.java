package de.immomaster.settlement.engine;

/** What an allocated cost line stands for (R-06, R-07, R-09). */
public enum CostShareKind {
  /** An ordinary cost item, allocated by its own key (R-06). */
  COST_ITEM,
  /** Heating base costs H × (1 − v), allocated by AGT or NHN (R-07). */
  HEATING_BASE,
  /** Heating consumption costs H × v, allocated by the heat meters (WVZ, R-07). */
  HEATING_CONSUMPTION,
  /** CO2 tenant share × (1 − v), allocated like the heating base costs (R-09). */
  CO2_BASE,
  /** CO2 tenant share × v, allocated like the heating consumption costs (R-09). */
  CO2_CONSUMPTION
}

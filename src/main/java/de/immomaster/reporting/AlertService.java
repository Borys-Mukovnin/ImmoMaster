package de.immomaster.reporting;

import java.time.LocalDate;
import java.util.List;

/** Open alerts for the dashboard (F-60 "offene Alerts", F-64). */
public interface AlertService {

  /**
   * Collects the open alerts of all alert sources at a reference date.
   *
   * <p>Needs a logged-in user with a read role (ADMIN, CLERK or MANAGEMENT): some sources call
   * role-checked services of other modules, e.g. the settlement pre-check.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @param referenceDate the reference date (Stichtag)
   * @return the alerts, CRITICAL first, then WARNING, then INFO; within a level by property ID
   *     (alerts without a property last), then in the order of their source
   */
  List<Alert> openAlerts(Long propertyId, LocalDate referenceDate);
}

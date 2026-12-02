package de.immomaster.reporting.internal;

import de.immomaster.reporting.Alert;
import java.time.LocalDate;
import java.util.List;

/**
 * One kind of alert (e.g. lease end, arrears). Every Spring bean implementing this is collected by
 * the {@link de.immomaster.reporting.AlertService}, so a new alert type is just a new bean.
 */
public interface AlertSource {

  /**
   * Returns the open alerts of this kind.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @param referenceDate the reference date
   * @return the alerts, in the order they should be shown within their level
   */
  List<Alert> alerts(Long propertyId, LocalDate referenceDate);
}

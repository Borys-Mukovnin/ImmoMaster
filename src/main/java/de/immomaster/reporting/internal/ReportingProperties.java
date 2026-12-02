package de.immomaster.reporting.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the reporting module ({@code config/reporting.yml}).
 *
 * @param leaseEndAlertDays how many days ahead a lease end raises an alert (F-64: 90)
 */
@ConfigurationProperties("immomaster.reporting")
record ReportingProperties(Integer leaseEndAlertDays) {

  ReportingProperties {
    if (leaseEndAlertDays == null) {
      leaseEndAlertDays = 90;
    }
    if (leaseEndAlertDays < 0) {
      throw new IllegalArgumentException(
          "immomaster.reporting.lease-end-alert-days must not be negative: " + leaseEndAlertDays);
    }
  }
}

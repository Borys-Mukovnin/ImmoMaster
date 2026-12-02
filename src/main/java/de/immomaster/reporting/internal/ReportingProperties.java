package de.immomaster.reporting.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the reporting module ({@code config/reporting.yml}). Required, so a missing or
 * misspelled key fails at startup instead of silently using a default.
 *
 * @param leaseEndAlertDays how many days ahead a lease end raises an alert (F-64: 90)
 */
@ConfigurationProperties("immomaster.reporting")
record ReportingProperties(Integer leaseEndAlertDays) {

  ReportingProperties {
    if (leaseEndAlertDays == null || leaseEndAlertDays < 0) {
      throw new IllegalArgumentException(
          "immomaster.reporting.lease-end-alert-days must be set and not negative, is "
              + leaseEndAlertDays);
    }
  }
}

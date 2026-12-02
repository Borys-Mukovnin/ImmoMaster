package de.immomaster.ledger.internal;

import java.time.YearMonth;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Scheduler of the monthly charges (F-20, UC-16): by default on the 1st of each month, see {@code
 * immomaster.ledger.monthly-charges-cron} in {@code config/ledger.yml}. Each lease is generated in
 * its own transaction, so one faulty lease does not stop the others; it is retried on the next run.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class MonthlyChargeJob {

  private static final Logger log = LoggerFactory.getLogger(MonthlyChargeJob.class);

  private final MonthlyChargeService service;

  MonthlyChargeJob(MonthlyChargeService service) {
    this.service = service;
  }

  @Scheduled(
      cron = "${immomaster.ledger.monthly-charges-cron}",
      zone = "${immomaster.ledger.monthly-charges-zone}")
  void run() {
    runUpTo(service.currentMonth());
  }

  /** Generates the missing charges of all leases up to a month; returns the generated months. */
  int runUpTo(YearMonth upTo) {
    List<Long> leaseIds = service.leasesUpTo(upTo);
    int months = 0;
    int failures = 0;
    for (long leaseId : leaseIds) {
      try {
        months += service.generateFor(leaseId, upTo);
      } catch (RuntimeException e) {
        failures++;
        log.warn("Monthly charges for lease {} failed: {}", leaseId, e.getMessage());
      }
    }
    service.logRun(upTo, leaseIds.size(), months, failures);
    return months;
  }
}

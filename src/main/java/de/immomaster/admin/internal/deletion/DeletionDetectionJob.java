package de.immomaster.admin.internal.deletion;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Detects due former tenants monthly (F-82, UC-15). The schedule is {@code
 * immomaster.admin.retention.detection-cron} in {@code config/admin.yml}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class DeletionDetectionJob {

  private final DeletionRunService service;

  DeletionDetectionJob(DeletionRunService service) {
    this.service = service;
  }

  @Scheduled(
      cron = "${immomaster.admin.retention.detection-cron}",
      zone = "${immomaster.admin.retention.purge-zone}")
  void run() {
    service.detect(DeletionRunService.SYSTEM);
  }
}

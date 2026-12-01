package de.immomaster.admin.internal.retention;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Runs the retention purge monthly (F-82, spec 3.7). The schedule is {@code
 * immomaster.admin.retention.purge-cron} in {@code config/admin.yml}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class RetentionPurgeJob {

  private final RetentionPurgeService purgeService;

  RetentionPurgeJob(RetentionPurgeService purgeService) {
    this.purgeService = purgeService;
  }

  @Scheduled(
      cron = "${immomaster.admin.retention.purge-cron}",
      zone = "${immomaster.admin.retention.purge-zone}")
  void run() {
    purgeService.purge();
  }
}

package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envers writes audit rows only on commit, so this test commits for real and removes its data
 * afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SettlementAuditTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;
  @Autowired SettlementPeriodRepository periods;

  private Long propertyId;
  private Long periodId;

  @AfterEach
  void cleanUp() {
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM settlement_period_aud WHERE id = ?", Integer.class, periodId);
    jdbc.update("DELETE FROM settlement_period_aud WHERE id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    for (Integer rev : revs) {
      jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
    }
  }

  @Test
  @DisplayName("F-81: releasing a period is audited incl. status, release number and timestamps")
  void auditsRelease() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Audit', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    tx.executeWithoutResult(status ->
        periodId =
            periods.save(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025))).getId());
    tx.executeWithoutResult(
        status -> periods.findById(periodId).orElseThrow().markReleased(Instant.now(), "clerk"));

    List<Map<String, Object>> revisions =
        jdbc.queryForList(
            "SELECT status, release_number, released_by, created_at FROM settlement_period_aud"
                + " WHERE id = ? ORDER BY rev",
            periodId);
    assertThat(revisions).hasSize(2);
    assertThat(revisions.get(0).get("status")).isEqualTo("OPEN");
    assertThat(revisions.get(1).get("status")).isEqualTo("RELEASED");
    assertThat(((Number) revisions.get(1).get("release_number")).intValue()).isEqualTo(1);
    assertThat(revisions.get(1).get("released_by")).isEqualTo("clerk");
    assertThat(revisions.get(0).get("created_at")).isNotNull();
  }
}

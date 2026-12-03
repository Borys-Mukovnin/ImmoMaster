package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.settlement.SettlementStatus;
import java.math.BigDecimal;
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
 * Envers writes audit rows only on commit, so these tests commit for real and remove their data
 * afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SettlementAuditTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository parties;
  @Autowired SettlementLineRepository lines;

  private Long propertyId;
  private Long leaseId;
  private Long costItemId;
  private Long periodId;

  // Delete revisions (revtype 2) only keep the ID, so audit rows are matched by the IDs that ever
  // belonged to this test's period or cost item.
  private static final String PARTY_IDS =
      "SELECT id FROM party_settlement_aud WHERE settlement_period_id = ?";
  private static final String LINE_IDS =
      "SELECT id FROM settlement_line_aud WHERE cost_item_id = ?";

  @AfterEach
  void cleanUp() {
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM settlement_period_aud WHERE id = ?"
                + " UNION SELECT rev FROM party_settlement_aud WHERE id IN ("
                + PARTY_IDS
                + ") UNION SELECT rev FROM settlement_line_aud WHERE id IN ("
                + LINE_IDS
                + ")",
            Integer.class,
            periodId,
            periodId,
            costItemId);
    jdbc.update("DELETE FROM settlement_line_aud WHERE id IN (" + LINE_IDS + ")", costItemId);
    jdbc.update("DELETE FROM party_settlement_aud WHERE id IN (" + PARTY_IDS + ")", periodId);
    jdbc.update("DELETE FROM settlement_period_aud WHERE id = ?", periodId);
    jdbc.update(
        "DELETE FROM settlement_line WHERE party_settlement_id IN"
            + " (SELECT id FROM party_settlement WHERE settlement_period_id = ?)",
        periodId);
    jdbc.update("DELETE FROM party_settlement WHERE settlement_period_id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    jdbc.update("DELETE FROM cost_item WHERE id = ?", costItemId);
    jdbc.update("DELETE FROM lease WHERE id = ?", leaseId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    for (Integer rev : revs) {
      jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
    }
  }

  private void insertFixtures() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Audit', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-AUDIT-1', 'RESIDENTIAL', DATE '2020-01-01') RETURNING id",
            Long.class);
    costItemId =
        jdbc.queryForObject(
            "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
                + " SELECT ?, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 2),"
                + " (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser' RETURNING id",
            Long.class,
            propertyId);
  }

  @Test
  @DisplayName("F-81: releasing a period is audited incl. status, release number and audit columns")
  void auditsRelease() {
    insertFixtures();
    tx.executeWithoutResult(status ->
        periodId =
            periods.save(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025))).getId());
    tx.executeWithoutResult(status -> {
      SettlementPeriod period = periods.findById(periodId).orElseThrow();
      period.setStatus(SettlementStatus.CALCULATED);
      period.recordControlTotals(true);
      period.markReleased(Instant.now(), "clerk");
    });

    List<Map<String, Object>> revisions =
        jdbc.queryForList(
            "SELECT status, release_number, released_by, created_at, created_by"
                + " FROM settlement_period_aud WHERE id = ? ORDER BY rev",
            periodId);
    assertThat(revisions).hasSize(2);
    assertThat(revisions.get(0).get("status")).isEqualTo("OPEN");
    assertThat(revisions.get(1).get("status")).isEqualTo("RELEASED");
    assertThat(((Number) revisions.get(1).get("release_number")).intValue()).isEqualTo(1);
    assertThat(revisions.get(1).get("released_by")).isEqualTo("clerk");
    assertThat(revisions.get(0).get("created_at")).isNotNull();
    assertThat(revisions.get(0).get("created_by")).isEqualTo("system");
  }

  @Test
  @DisplayName("F-81: replacing calculation results leaves delete revisions for parties and lines")
  void auditsDeletedResults() {
    insertFixtures();
    tx.executeWithoutResult(status -> {
      SettlementPeriod period =
          periods.save(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025)));
      periodId = period.getId();
      PartySettlement party =
          parties.save(
              new PartySettlement(
                  period,
                  leaseId,
                  DateRange.ofYear(2025),
                  365,
                  Money.of("1000"),
                  Money.of("900"),
                  Money.of("1200"),
                  Money.of("-100")));
      lines.save(
          new SettlementLine(
              party, costItemId, BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("100")));
    });
    tx.executeWithoutResult(status -> {
      lines.deleteAll(lines.findByPeriodId(periodId));
      parties.deleteAll(parties.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId));
    });

    assertThat(
            jdbc.queryForList(
                "SELECT revtype FROM party_settlement_aud WHERE id IN ("
                    + PARTY_IDS
                    + ") ORDER BY rev",
                Integer.class,
                periodId))
        .containsExactly(0, 2);
    assertThat(
            jdbc.queryForList(
                "SELECT revtype FROM settlement_line_aud WHERE id IN ("
                    + LINE_IDS
                    + ") ORDER BY rev",
                Integer.class,
                costItemId))
        .containsExactly(0, 2);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM party_settlement WHERE settlement_period_id = ?",
                Integer.class,
                periodId))
        .isZero();
  }
}

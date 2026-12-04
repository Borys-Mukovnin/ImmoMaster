package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Envers writes audit rows only on commit, so this test commits for real (no rollback) and removes
 * its data afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CostsAuditTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;
  @Autowired CostTypeRepository costTypes;
  @Autowired AllocationKeyRepository allocationKeys;
  @Autowired CostItemRepository costItems;
  @Autowired InvoiceRepository invoices;
  @Autowired de.immomaster.costs.AllocationKeyService allocationKeyService;

  private Long propertyId;
  private Long costItemId;
  private Long invoiceId;

  @AfterEach
  void cleanUp() {
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM cost_item_aud WHERE id = ? UNION SELECT rev FROM invoice_aud WHERE id = ?",
            Integer.class,
            costItemId,
            invoiceId);
    jdbc.update("DELETE FROM invoice_aud WHERE id = ?", invoiceId);
    jdbc.update("DELETE FROM cost_item_aud WHERE id = ?", costItemId);
    jdbc.update("DELETE FROM invoice WHERE id = ?", invoiceId);
    jdbc.update("DELETE FROM cost_item WHERE id = ?", costItemId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    for (Integer rev : revs) {
      jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
    }
  }

  @Test
  @DisplayName("F-81: cost items and invoices are audited incl. timestamps")
  void auditsCostItemsAndInvoices() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Audit', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    tx.executeWithoutResult(status -> {
      CostItem item =
          costItems.save(
              new CostItem(
                  propertyId,
                  2025,
                  costTypes.findByBetrkvNumber(2).orElseThrow(),
                  allocationKeys.findByCode("NHN").orElseThrow(),
                  "Wasser"));
      costItemId = item.getId();
      invoiceId =
          invoices
              .save(
                  new Invoice(
                      item,
                      LocalDate.of(2025, 3, 1),
                      "R-1",
                      DateRange.ofYear(2025),
                      Money.of("120.50")))
              .getId();
    });
    tx.executeWithoutResult(
        status -> costItems.findById(costItemId).orElseThrow().setContractor("Stadtwerke"));

    List<Map<String, Object>> itemRevisions =
        jdbc.queryForList(
            "SELECT revtype, contractor, cost_type_id, created_at FROM cost_item_aud"
                + " WHERE id = ? ORDER BY rev",
            costItemId);
    assertThat(itemRevisions).hasSize(2);
    assertThat(((Number) itemRevisions.get(0).get("revtype")).intValue()).isZero();
    assertThat(itemRevisions.get(1).get("contractor")).isEqualTo("Stadtwerke");
    assertThat(itemRevisions.get(0).get("cost_type_id")).isNotNull();
    assertThat(itemRevisions.get(0).get("created_at")).isNotNull();

    assertThat(
            jdbc.queryForObject(
                "SELECT amount FROM invoice_aud WHERE id = ?",
                java.math.BigDecimal.class,
                invoiceId))
        .isEqualByComparingTo("120.50");
  }

  @Test
  @DisplayName("F-81: changing the flags of a cost type is audited")
  void auditsCostTypeChanges() {
    long waterId = costTypes.findByBetrkvNumber(2).orElseThrow().getId();
    try {
      tx.executeWithoutResult(status ->
          costTypes.findById(waterId).orElseThrow().update("Wasserversorgung", false, false));
      List<Map<String, Object>> revisions =
          jdbc.queryForList(
              "SELECT revtype, allocatable, betrkv_number FROM cost_type_aud WHERE id = ?"
                  + " ORDER BY rev",
              waterId);
      assertThat(revisions).hasSize(1);
      assertThat(((Number) revisions.get(0).get("revtype")).intValue()).isEqualTo(1);
      assertThat(revisions.get(0).get("allocatable")).isEqualTo(false);
      assertThat(((Number) revisions.get(0).get("betrkv_number")).intValue()).isEqualTo(2);
    } finally {
      tx.executeWithoutResult(status ->
          costTypes.findById(waterId).orElseThrow().update("Wasserversorgung", true, false));
      List<Integer> revs =
          jdbc.queryForList("SELECT rev FROM cost_type_aud WHERE id = ?", Integer.class, waterId);
      jdbc.update("DELETE FROM cost_type_aud WHERE id = ?", waterId);
      for (Integer rev : revs) {
        jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
      }
    }
  }

  @Test
  @DisplayName("F-81: changing the texts of an allocation key is audited with the user (E-19)")
  void auditsAllocationKeyChanges() {
    AllocationKey mse = allocationKeys.findByCode("MSE").orElseThrow();
    long id = mse.getId();
    String name = mse.getName();
    String description = mse.getDescription();
    try {
      SecurityContextHolder.getContext()
          .setAuthentication(new TestingAuthenticationToken("admin1", "x", "ROLE_ADMIN"));
      allocationKeyService.update(id, "Mischschlüssel", "Neu", mse.getVersion());
      List<Map<String, Object>> revisions =
          jdbc.queryForList(
              "SELECT a.revtype, a.code, a.name, a.description, r.username"
                  + " FROM allocation_key_aud a JOIN revinfo r ON r.rev = a.rev"
                  + " WHERE a.id = ? ORDER BY a.rev",
              id);
      assertThat(revisions).hasSize(1);
      assertThat(((Number) revisions.get(0).get("revtype")).intValue()).isEqualTo(1);
      assertThat(revisions.get(0).get("code")).isEqualTo("MSE");
      assertThat(revisions.get(0).get("name")).isEqualTo("Mischschlüssel");
      assertThat(revisions.get(0).get("description")).isEqualTo("Neu");
      assertThat(revisions.get(0).get("username")).isEqualTo("admin1");
    } finally {
      SecurityContextHolder.clearContext();
      tx.executeWithoutResult(
          status -> allocationKeys.findById(id).orElseThrow().updateTexts(name, description));
      List<Integer> revs =
          jdbc.queryForList("SELECT rev FROM allocation_key_aud WHERE id = ?", Integer.class, id);
      jdbc.update("DELETE FROM allocation_key_aud WHERE id = ?", id);
      for (Integer rev : revs) {
        jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
      }
    }
  }
}

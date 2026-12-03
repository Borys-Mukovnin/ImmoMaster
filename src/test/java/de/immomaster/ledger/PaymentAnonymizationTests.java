package de.immomaster.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.iban.IbanCipher;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PaymentAnonymizationService} with real commits, because Envers writes its history only
 * then. The data is committed and removed again after each test.
 */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PaymentAnonymizationTests.KEY)
@Import(TestcontainersConfiguration.class)
class PaymentAnonymizationTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final long LEASE = 18_201;
  private static final long OTHER_LEASE = 18_202;
  private static final long PAYMENT = 18_211;
  private static final long PAYMENT_WITHOUT_DATA = 18_212;
  private static final long OTHER_PAYMENT = 18_213;
  private static final int REVISION_OPEN = 1_820_001;
  private static final int REVISION_ASSIGNED = 1_820_002;

  @Autowired PaymentAnonymizationService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  @BeforeEach
  void insertPaymentsWithHistory() {
    cleanUp();
    String iban = IbanCipher.fromBase64(KEY).encrypt("DE89370400440532013000");
    for (long lease : List.of(LEASE, OTHER_LEASE)) {
      jdbc.update(
          "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
              + " OVERRIDING SYSTEM VALUE VALUES (?, ?, 'RESIDENTIAL', '2020-01-01', '2023-06-30',"
              + " FALSE)",
          lease,
          "V-PA-" + lease);
    }
    insertPayment(PAYMENT, LEASE, iban, "Miete Erika Beispiel");
    insertPayment(PAYMENT_WITHOUT_DATA, LEASE, null, null);
    insertPayment(OTHER_PAYMENT, OTHER_LEASE, iban, "Miete Max Muster");
    for (int revision : List.of(REVISION_OPEN, REVISION_ASSIGNED)) {
      jdbc.update("INSERT INTO revinfo (rev, revtstmp) VALUES (?, 0)", revision);
    }
    insertHistory(PAYMENT, REVISION_OPEN, 0, null, iban, "Miete Erika Beispiel");
    insertHistory(PAYMENT, REVISION_ASSIGNED, 1, LEASE, iban, "Miete Erika Beispiel");
    insertHistory(OTHER_PAYMENT, REVISION_OPEN, 0, OTHER_LEASE, iban, "Miete Max Muster");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM payment_aud WHERE id BETWEEN ? AND ?", PAYMENT, OTHER_PAYMENT);
    jdbc.update("DELETE FROM payment WHERE id BETWEEN ? AND ?", PAYMENT, OTHER_PAYMENT);
    jdbc.update("DELETE FROM lease WHERE id IN (?, ?)", LEASE, OTHER_LEASE);
    jdbc.update("DELETE FROM revinfo WHERE rev IN (?, ?)", REVISION_OPEN, REVISION_ASSIGNED);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82, T-24: no IBAN or remittance text is left in the payments or their history")
  void removesPersonalDataFromPaymentsAndHistory() {
    assertThat(service.anonymizePayments(LEASE)).as("payments with personal data").isEqualTo(1);

    assertThat(personalData(PAYMENT))
        .as("current row, both old revisions and the one Envers wrote at commit")
        .hasSize(4)
        .allSatisfy(row -> assertThat(row.values()).containsOnlyNulls());
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: amount, date, designation and lease of the payment stay")
  void keepsTheBooking() {
    service.anonymizePayments(LEASE);

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM payment WHERE id = ? AND lease_id = ? AND amount = 750.00"
                    + " AND payment_date = '2023-05-03' AND designation = 'BASE_RENT'",
                Integer.class,
                PAYMENT,
                LEASE))
        .isEqualTo(1);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: payments of other leases are not touched")
  void leavesOtherLeasesAlone() {
    service.anonymizePayments(LEASE);

    assertThat(personalData(OTHER_PAYMENT))
        .hasSize(2)
        .allSatisfy(row -> assertThat(row.values()).doesNotContainNull());
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: a second run and an unknown lease change nothing")
  void isIdempotent() {
    service.anonymizePayments(LEASE);

    assertThat(service.anonymizePayments(LEASE)).isZero();
    assertThat(service.anonymizePayments(99_999_999)).isZero();
    assertThat(personalData(PAYMENT)).as("no further revision").hasSize(4);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: joins the caller's transaction; a rollback keeps payments and history")
  void rollsBackWithTheCaller() {
    tx.executeWithoutResult(status -> {
      service.anonymizePayments(LEASE);
      status.setRollbackOnly();
    });

    assertThat(personalData(PAYMENT))
        .hasSize(3)
        .allSatisfy(row -> assertThat(row.values()).doesNotContainNull());
  }

  @Test
  @WithMockUser(roles = {"CLERK", "MANAGEMENT"})
  @DisplayName("F-82, 3.3.1: only administrators may anonymize")
  void onlyForAdmins() {
    assertThatThrownBy(() -> service.anonymizePayments(LEASE))
        .isInstanceOf(AccessDeniedException.class);
  }

  private void insertPayment(long id, long leaseId, String iban, String remittanceInfo) {
    jdbc.update(
        "INSERT INTO payment (id, lease_id, payment_date, amount, payer_iban, remittance_info,"
            + " designation) OVERRIDING SYSTEM VALUE"
            + " VALUES (?, ?, '2023-05-03', 750, ?, ?, 'BASE_RENT')",
        id,
        leaseId,
        iban,
        remittanceInfo);
  }

  private void insertHistory(
      long id, int revision, int type, Long leaseId, String iban, String remittanceInfo) {
    jdbc.update(
        "INSERT INTO payment_aud (id, rev, revtype, lease_id, payment_date, amount, payer_iban,"
            + " remittance_info, source) VALUES (?, ?, ?, ?, '2023-05-03', 750, ?, ?, 'MANUAL')",
        id,
        revision,
        type,
        leaseId,
        iban,
        remittanceInfo);
  }

  private List<Map<String, Object>> personalData(long paymentId) {
    return jdbc.queryForList(
        "SELECT payer_iban, remittance_info FROM payment WHERE id = ?"
            + " UNION ALL SELECT payer_iban, remittance_info FROM payment_aud WHERE id = ?",
        paymentId,
        paymentId);
  }
}

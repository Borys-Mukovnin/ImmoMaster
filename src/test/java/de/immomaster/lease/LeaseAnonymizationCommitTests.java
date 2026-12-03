package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link LeaseAnonymizationService#anonymizeLease} with a real commit, so Envers writes its history
 * row (it only does so at commit). Kept apart from {@link LeaseAnonymizationIntegrationTests},
 * whose test transaction is rolled back; the data is committed and removed again after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LeaseAnonymizationCommitTests {

  private static final long PROPERTY = 9761;
  private static final long UNIT = 9762;
  private static final long LEASE = 9763;
  private static final long DEPOSIT = 9764;
  private static final int OLD_REVISION = 976_001;

  @Autowired LeaseAnonymizationService anonymization;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  @BeforeEach
  void insertEndedLeaseWithNoteAndHistory() {
    cleanUp();
    jdbc.update(
        "INSERT INTO property (id, name, street, house_number, postal_code, city)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, 'Commithaus', 'Teststraße', '41', '42651',"
            + " 'Solingen')",
        PROPERTY);
    jdbc.update(
        "INSERT INTO rental_unit (id, property_id, code, unit_type, living_area)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, ?, 'EG', 'APARTMENT', 70)",
        UNIT,
        PROPERTY);
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, 'V-C-1', 'RESIDENTIAL', '2020-01-01',"
            + " '2023-06-30', FALSE)",
        LEASE);
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " VALUES (?, ?, 1, '2020-01-01', '2023-06-30')",
        LEASE,
        UNIT);
    jdbc.update(
        "INSERT INTO deposit (id, lease_id, deposit_type, amount, offset_note)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, ?, 'CASH', 1500, 'Herr C: Schaden verrechnet')",
        DEPOSIT,
        LEASE);
    jdbc.update("INSERT INTO revinfo (rev, revtstmp) VALUES (?, 0)", OLD_REVISION);
    jdbc.update(
        "INSERT INTO deposit_aud (id, rev, revtype, lease_id, deposit_type, amount, offset_note)"
            + " VALUES (?, ?, 0, ?, 'CASH', 1500, 'Herr C: erste Notiz')",
        DEPOSIT,
        OLD_REVISION,
        LEASE);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM deposit_aud WHERE lease_id = ?", LEASE);
    jdbc.update("DELETE FROM lease_aud WHERE id = ?", LEASE);
    jdbc.update("DELETE FROM deposit WHERE lease_id = ?", LEASE);
    jdbc.update("DELETE FROM lease_unit WHERE lease_id = ?", LEASE);
    jdbc.update("DELETE FROM lease WHERE id = ?", LEASE);
    jdbc.update("DELETE FROM rental_unit WHERE id = ?", UNIT);
    jdbc.update("DELETE FROM property WHERE id = ?", PROPERTY);
    jdbc.update("DELETE FROM revinfo WHERE rev = ?", OLD_REVISION);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: after commit no offset note is left in the deposit or its history")
  void noNoteLeftAfterCommit() {
    Boolean anonymized =
        tx.execute(status -> anonymization.anonymizeLease(LEASE, LocalDate.of(2026, 12, 3)));

    assertThat(anonymized).isTrue();
    assertThat(
            jdbc.queryForList(
                "SELECT offset_note FROM deposit WHERE id = ?"
                    + " UNION ALL SELECT offset_note FROM deposit_aud WHERE id = ?",
                String.class,
                DEPOSIT,
                DEPOSIT))
        .as("current row, old revision and the revision Envers wrote at commit")
        .hasSize(3)
        .containsOnlyNulls();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM deposit_aud WHERE id = ? AND revtype = 1",
                Integer.class,
                DEPOSIT))
        .as("Envers recorded the change")
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease_aud WHERE id = ? ORDER BY rev DESC LIMIT 1",
                LocalDate.class,
                LEASE))
        .isEqualTo(LocalDate.of(2026, 12, 3));
  }
}

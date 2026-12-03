package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** {@link LeaseAnonymizationService} on {@code lease/lease-anonymization.sql}. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@Sql("/lease/lease-anonymization.sql")
class LeaseAnonymizationIntegrationTests {

  private static final long LEASE_11 = 9731;
  private static final long LEASE_RUNNING = 9732;
  private static final long LEASE_DONE = 9733;
  private static final long LEASE_DRAFT = 9734;
  private static final long MIETER_11 = 9721;
  private static final long CO_TENANT = 9722;
  private static final long NEW_TENANT = 9723;
  private static final LocalDate RUN_DAY = LocalDate.of(2026, 12, 3);

  @Autowired LeaseAnonymizationService anonymization;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  private static LocalDate d(int year, int month, int day) {
    return LocalDate.of(year, month, day);
  }

  @Test
  @DisplayName("F-82/T-24: ended leases with their parties; anonymized leases and drafts excluded")
  void endedLeases() {
    List<EndedLeaseParties> ended = ours(anonymization.endedLeases(d(2024, 12, 3)));

    assertThat(ended)
        .extracting(e -> e.lease().id(), e -> e.lease().leaseNumber(), e -> e.lease().endDate())
        .containsExactly(tuple(LEASE_11, "V-A-11", d(2023, 6, 30)));
    assertThat(ended.get(0).lease().propertyId()).isEqualTo(9701L);
    assertThat(ended.get(0).partyPersonIds()).containsExactly(MIETER_11, CO_TENANT);
  }

  @Test
  @DisplayName("F-82: the end date counts inclusively; a later end is not yet due")
  void endedLeasesBoundary() {
    assertThat(ours(anonymization.endedLeases(d(2023, 6, 30))))
        .extracting(e -> e.lease().id())
        .containsExactly(LEASE_11);
    assertThat(ours(anonymization.endedLeases(d(2023, 6, 29)))).isEmpty();
  }

  @Test
  @DisplayName("F-82/E-11: a person still or again renting is active; a co-tenant who left is not")
  void hasActiveLease() {
    assertThat(anonymization.hasActiveLease(MIETER_11, RUN_DAY))
        .as("Mieter11's lease ended 30.06.2023")
        .isFalse();
    assertThat(anonymization.hasActiveLease(MIETER_11, d(2023, 6, 30)))
        .as("last day of the lease")
        .isTrue();
    assertThat(anonymization.hasActiveLease(CO_TENANT, RUN_DAY))
        .as("left the running lease V-A-RUN on 31.12.2022")
        .isFalse();
    assertThat(anonymization.hasActiveLease(CO_TENANT, d(2022, 12, 31))).isTrue();
    assertThat(anonymization.hasActiveLease(NEW_TENANT, RUN_DAY))
        .as("a draft starting 2026 counts: anonymization cannot be undone")
        .isTrue();
    assertThat(anonymization.hasActiveLease(-1, RUN_DAY)).isFalse();
  }

  @Test
  @DisplayName("F-82/E-11: a former tenant whose new lease starts after the run day rents again")
  void rentsAgainLater() {
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (9735, 'V-A-AGAIN', 'RESIDENTIAL', '2027-03-01',"
            + " NULL, FALSE)");
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (9735, ?, 'MAIN_TENANT', '2027-03-01')",
        MIETER_11);

    assertThat(anonymization.hasActiveLease(MIETER_11, RUN_DAY)).isTrue();
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName(
      "F-82/T-24: anonymizing clears the offset note and the remark, also in the history; amounts and other"
          + " leases stay")
  void anonymizeLease() {
    jdbc.update("UPDATE lease SET remark = 'Übergabe an Frau Mieter11' WHERE id = ?", LEASE_11);
    jdbc.update("UPDATE deposit SET excess_reason = 'Wunsch von Frau Mieter11' WHERE id = 9741");
    jdbc.update(
        "UPDATE deposit_aud SET excess_reason = 'Wunsch von Frau Mieter11' WHERE id = 9741");
    assertThat(anonymization.anonymizeLease(LEASE_11, RUN_DAY)).isTrue();
    em.flush();

    assertThat(jdbc.queryForObject("SELECT remark FROM lease WHERE id = ?", String.class, LEASE_11))
        .as("the remark may name persons")
        .isNull();

    assertThat(jdbc.queryForMap("SELECT anonymized_on, end_date FROM lease WHERE id = ?", LEASE_11))
        .containsEntry("anonymized_on", Date.valueOf(RUN_DAY))
        .containsEntry("end_date", Date.valueOf(d(2023, 6, 30)));
    assertThat(
            jdbc.queryForMap(
                "SELECT offset_note, amount, refund_amount FROM deposit WHERE id = 9741"))
        .containsEntry("offset_note", null)
        .satisfies(row -> {
          assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("1500");
          assertThat((BigDecimal) row.get("refund_amount")).isEqualByComparingTo("1200");
        });
    assertThat(
            jdbc.queryForList("SELECT offset_note FROM deposit_aud WHERE id = 9741", String.class))
        .as("history of the deposit")
        .containsOnlyNulls();
    assertThat(
            jdbc.queryForList(
                "SELECT excess_reason FROM deposit WHERE id = 9741 UNION ALL"
                    + " SELECT excess_reason FROM deposit_aud WHERE id = 9741",
                String.class))
        .as("F-82: the excess reason may name the tenant")
        .containsOnlyNulls();
    assertThat(
            jdbc.queryForList("SELECT offset_note FROM deposit_aud WHERE id = 9742", String.class))
        .as("other lease untouched")
        .containsExactly("Bleibt");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease_party WHERE lease_id = ?", Integer.class, LEASE_11))
        .as("party links stay; persons are anonymized in masterdata")
        .isEqualTo(2);
    assertThat(ours(anonymization.endedLeases(RUN_DAY)))
        .as("no longer a candidate")
        .extracting(e -> e.lease().id())
        .doesNotContain(LEASE_11);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: anonymizing again changes nothing and keeps the first day")
  void anonymizeIsIdempotent() {
    assertThat(anonymization.anonymizeLease(LEASE_DONE, RUN_DAY)).isFalse();
    assertThat(anonymization.anonymizeLease(LEASE_11, RUN_DAY)).isTrue();
    assertThat(anonymization.anonymizeLease(LEASE_11, RUN_DAY.plusMonths(1))).isFalse();
    em.flush();

    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, LEASE_DONE))
        .isEqualTo(d(2025, 1, 1));
    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, LEASE_11))
        .isEqualTo(RUN_DAY);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: running leases, drafts and unknown leases are rejected")
  void anonymizeRejectsRunningLeases() {
    assertThatThrownBy(() -> anonymization.anonymizeLease(LEASE_RUNNING, RUN_DAY))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("V-A-RUN");
    assertThatThrownBy(() -> anonymization.anonymizeLease(LEASE_DRAFT, RUN_DAY))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> anonymization.anonymizeLease(LEASE_11, d(2023, 6, 29)))
        .as("not ended yet on that day")
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> anonymization.anonymizeLease(-1, RUN_DAY))
        .isInstanceOf(NoSuchElementException.class);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: publishes LeaseAnonymizedEvent once, not for an already anonymized lease")
  void publishesEvent() {
    anonymization.anonymizeLease(LEASE_11, RUN_DAY);
    anonymization.anonymizeLease(LEASE_11, RUN_DAY);
    anonymization.anonymizeLease(LEASE_DONE, RUN_DAY);

    assertThat(events.stream(LeaseAnonymizedEvent.class))
        .containsExactly(new LeaseAnonymizedEvent(LEASE_11));
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-82: isAnonymized is true from the anonymization on, false for unknown leases")
  void isAnonymized() {
    assertThat(anonymization.isAnonymized(LEASE_DONE)).isTrue();
    assertThat(anonymization.isAnonymized(-1)).isFalse();
    assertThat(anonymization.isAnonymized(LEASE_11)).isFalse();

    anonymization.anonymizeLease(LEASE_11, RUN_DAY);

    assertThat(anonymization.isAnonymized(LEASE_11)).isTrue();
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-82/3.3.1: only administrators may anonymize")
  void anonymizeNeedsAdmin() {
    assertThatThrownBy(() -> anonymization.anonymizeLease(LEASE_11, RUN_DAY))
        .isInstanceOf(AccessDeniedException.class);
  }

  private static List<EndedLeaseParties> ours(List<EndedLeaseParties> found) {
    return found.stream().filter(e -> e.lease().id() >= 9731 && e.lease().id() <= 9734).toList();
  }
}

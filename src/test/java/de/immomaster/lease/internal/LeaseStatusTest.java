package de.immomaster.lease.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.lease.LeaseStatus;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.TerminatingParty;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LeaseStatusTest {

  private static final LocalDate START = LocalDate.of(2025, 1, 1);

  private static Lease active(LocalDate endDate) {
    Lease lease = new Lease("V-2025-001", LeaseType.RESIDENTIAL, START, endDate, 3);
    lease.finishDraft();
    return lease;
  }

  @Test
  @DisplayName("2.3.3: draft, future, active and ended are derived from the dates")
  void derivedFromDates() {
    Lease draft = new Lease("V-2025-002", LeaseType.RESIDENTIAL, START, null, 3);
    assertThat(draft.statusOn(LocalDate.of(2025, 6, 1))).isEqualTo(LeaseStatus.DRAFT);

    Lease fixedTerm = active(LocalDate.of(2025, 12, 31));
    assertThat(fixedTerm.statusOn(LocalDate.of(2024, 12, 31))).isEqualTo(LeaseStatus.FUTURE);
    assertThat(fixedTerm.statusOn(START)).isEqualTo(LeaseStatus.ACTIVE);
    assertThat(fixedTerm.statusOn(LocalDate.of(2025, 12, 31)))
        .as("a fixed term without termination is active to its last day")
        .isEqualTo(LeaseStatus.ACTIVE);
    assertThat(fixedTerm.statusOn(LocalDate.of(2026, 1, 1))).isEqualTo(LeaseStatus.ENDED);
  }

  @Test
  @DisplayName("F-13, 2.3.3: terminated from the receipt to the end, ended after the end")
  void terminated() {
    Lease lease = active(null);
    lease.terminate(LocalDate.of(2027, 4, 5), TerminatingParty.TENANT, LocalDate.of(2027, 7, 31));

    assertThat(lease.statusOn(LocalDate.of(2027, 4, 4))).isEqualTo(LeaseStatus.ACTIVE);
    assertThat(lease.statusOn(LocalDate.of(2027, 4, 5))).isEqualTo(LeaseStatus.TERMINATED);
    assertThat(lease.statusOn(LocalDate.of(2027, 7, 31))).isEqualTo(LeaseStatus.TERMINATED);
    assertThat(lease.statusOn(LocalDate.of(2027, 8, 1))).isEqualTo(LeaseStatus.ENDED);
    assertThat(lease.getTerminatingParty()).isEqualTo(TerminatingParty.TENANT);
  }

  @Test
  @DisplayName("2.3.3, F-82: an anonymized lease is anonymized on every day")
  void anonymized() {
    Lease lease = active(LocalDate.of(2025, 12, 31));
    lease.anonymize(LocalDate.of(2036, 1, 1));

    assertThat(lease.statusOn(LocalDate.of(2025, 6, 1))).isEqualTo(LeaseStatus.ANONYMIZED);
  }

  @Test
  @DisplayName("F-13: parts that ran to the former end follow the lease, earlier ends stay")
  void followEnd() {
    LocalDate former = LocalDate.of(2026, 12, 31);
    LocalDate newEnd = LocalDate.of(2027, 3, 31);

    assertThat(Lease.followEnd(null, null, newEnd)).isEqualTo(newEnd);
    assertThat(Lease.followEnd(former, former, newEnd)).as("extended").isEqualTo(newEnd);
    assertThat(Lease.followEnd(LocalDate.of(2027, 6, 30), null, newEnd)).isEqualTo(newEnd);
    assertThat(Lease.followEnd(LocalDate.of(2026, 6, 30), former, newEnd))
        .isEqualTo(LocalDate.of(2026, 6, 30));
  }
}

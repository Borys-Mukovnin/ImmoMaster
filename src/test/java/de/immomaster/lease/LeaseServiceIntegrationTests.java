package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read API of the lease module for the ledger (#10, F-20, F-21) on {@code lease/lease-service.sql}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/lease-service.sql")
class LeaseServiceIntegrationTests {

  private static final long RENT = 9831;
  private static final long DRAFT = 9832;
  private static final long OLD = 9833;
  private static final long PERSON_A = 9821;
  private static final long GARAGE_LEASE_UNIT = 9852;

  @Autowired LeaseService leases;

  @Test
  @DisplayName("F-21: a lease is found by ID and by number, ignoring case and spaces")
  void findByIdAndNumber() {
    LeaseSummary byId = leases.findById(RENT).orElseThrow();
    assertThat(byId.leaseNumber()).isEqualTo("V-L-RENT");
    assertThat(byId.leaseType()).isEqualTo(LeaseType.RESIDENTIAL);
    assertThat(byId.propertyId()).isEqualTo(9801L);
    assertThat(byId.term()).isEqualTo(DateRange.from(LocalDate.of(2025, 1, 1)));
    assertThat(byId.draft()).isFalse();

    assertThat(leases.findByLeaseNumber("  v-l-rent ")).contains(byId);
    assertThat(leases.findByLeaseNumber("V-L-NONE")).isEmpty();
    assertThat(leases.findByLeaseNumber(" ")).isEmpty();
    assertThat(leases.findById(-1)).isEmpty();
    assertThat(leases.findById(DRAFT).orElseThrow().draft()).isTrue();
  }

  @Test
  @DisplayName("F-20: active leases in a period exclude drafts and leases outside the period")
  void activeLeasesIn() {
    assertThat(ours(leases.activeLeasesIn(DateRange.ofYear(2025)))).containsExactly(RENT);
    assertThat(
            ours(
                leases.activeLeasesIn(
                    DateRange.of(LocalDate.of(2024, 12, 31), LocalDate.of(2025, 1, 1)))))
        .containsExactly(RENT, OLD);
    assertThat(ours(leases.activeLeasesIn(DateRange.from(LocalDate.of(2030, 1, 1)))))
        .containsExactly(RENT);
  }

  @Test
  @DisplayName("F-20: leases of a property need a unit of it in the period")
  void leasesOfProperty() {
    assertThat(leases.leasesOfProperty(9801, DateRange.ofYear(2025)))
        .extracting(LeaseSummary::id)
        .containsExactly(RENT);
    assertThat(leases.leasesOfProperty(9802, DateRange.ofYear(2025))).isEmpty();
    assertThat(leases.leasesOfProperty(9802, DateRange.ofYear(2024)))
        .extracting(LeaseSummary::id, LeaseSummary::propertyId)
        .containsExactly(tuple(OLD, 9802L));
    assertThat(leases.leasesOfProperty(-1, DateRange.ofYear(2025))).isEmpty();
  }

  @Test
  @DisplayName("F-11/R-10: a rent change within the month splits the components by days")
  void rentComponentsSplitWithinMonth() {
    DateRange first = DateRange.of(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 3, 15));
    DateRange second = DateRange.of(LocalDate.of(2025, 3, 16), LocalDate.of(2025, 3, 31));

    assertThat(leases.rentComponentsFor(RENT, YearMonth.of(2025, 3)))
        .extracting(
            MonthlyRentComponent::type,
            MonthlyRentComponent::monthlyAmount,
            MonthlyRentComponent::leaseUnitId,
            MonthlyRentComponent::validWithinMonth)
        .containsExactly(
            tuple(RentComponentType.BASE_RENT, Money.of("500"), null, first),
            tuple(RentComponentType.ADDITIONAL_RENT, Money.of("40"), GARAGE_LEASE_UNIT, first),
            tuple(RentComponentType.PREPAYMENT_OPERATING, Money.of("100"), null, first),
            tuple(RentComponentType.BASE_RENT, Money.of("520"), null, second),
            tuple(RentComponentType.ADDITIONAL_RENT, Money.of("40"), GARAGE_LEASE_UNIT, second),
            tuple(RentComponentType.PREPAYMENT_OPERATING, Money.of("110"), null, second));
  }

  @Test
  @DisplayName(
      "F-11/R-10: a lease-unit component ends with its unit; nothing before the start or for"
          + " drafts")
  void rentComponentsEdges() {
    assertThat(leases.rentComponentsFor(RENT, YearMonth.of(2025, 7)))
        .extracting(MonthlyRentComponent::type, MonthlyRentComponent::validWithinMonth)
        .containsExactly(
            tuple(RentComponentType.BASE_RENT, DateRange.ofMonth(YearMonth.of(2025, 7))),
            tuple(
                RentComponentType.PREPAYMENT_OPERATING, DateRange.ofMonth(YearMonth.of(2025, 7))));
    assertThat(leases.rentComponentsFor(RENT, YearMonth.of(2024, 12))).isEmpty();
    assertThat(leases.rentComponentsFor(OLD, YearMonth.of(2025, 1)))
        .as("ended lease, open condition period")
        .isEmpty();
    assertThat(leases.rentComponentsFor(DRAFT, YearMonth.of(2025, 3))).isEmpty();
    assertThat(leases.rentComponentsFor(-1, YearMonth.of(2025, 3))).isEmpty();
  }

  @Test
  @DisplayName("F-12/F-21: parties of a lease with validity; leases of a person, newest first")
  void partiesAndLeasesOfPerson() {
    assertThat(leases.partiesOf(RENT))
        .extracting(
            LeasePartySummary::personId, LeasePartySummary::role, LeasePartySummary::validTo)
        .containsExactly(
            tuple(PERSON_A, PartyRole.MAIN_TENANT, null),
            tuple(9822L, PartyRole.CO_TENANT, LocalDate.of(2025, 3, 31)));
    assertThat(leases.partiesOf(-1)).isEmpty();

    assertThat(leases.leasesOfPerson(PERSON_A))
        .as("draft excluded, ended lease included")
        .extracting(LeaseSummary::id)
        .containsExactly(RENT, OLD);
  }

  private static List<Long> ours(List<LeaseSummary> found) {
    return found.stream().map(LeaseSummary::id).filter(id -> id >= 9831 && id <= 9833).toList();
  }
}

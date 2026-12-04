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
import org.springframework.jdbc.core.JdbcTemplate;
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
  @Autowired JdbcTemplate jdbc;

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

  @Test
  @DisplayName(
      "F-42/R-02/R-03: lease details of a property: lease units, condition periods with household"
          + " size, parties")
  void leaseDetailsOfProperty() {
    List<LeaseDetails> details = leases.leaseDetailsOfProperty(9801, DateRange.ofYear(2025));

    assertThat(details).extracting(d -> d.lease().id()).containsExactly(RENT);
    LeaseDetails rent = details.get(0);
    assertThat(rent.leaseUnits())
        .extracting(
            LeaseUnitSummary::leaseUnitId,
            LeaseUnitSummary::leaseId,
            LeaseUnitSummary::rentalUnitId,
            LeaseUnitSummary::active)
        .containsExactly(
            tuple(9851L, RENT, 9811L, DateRange.from(LocalDate.of(2025, 1, 1))),
            tuple(
                GARAGE_LEASE_UNIT,
                RENT,
                9812L,
                DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30))));
    assertThat(rent.leaseUnits().get(0).share()).isEqualByComparingTo("1");
    assertThat(rent.leaseUnits().get(1).share()).as("half garage").isEqualByComparingTo("0.5");
    assertThat(rent.conditionPeriods())
        .extracting(
            ConditionPeriodSummary::conditionPeriodId,
            ConditionPeriodSummary::valid,
            ConditionPeriodSummary::householdSize)
        .containsExactly(
            tuple(9841L, DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 15)), 2),
            tuple(9842L, DateRange.from(LocalDate.of(2025, 3, 16)), 3));
    assertThat(rent.parties())
        .as("F-45: all parties with validity, names come from masterdata")
        .extracting(
            LeasePartySummary::personId, LeasePartySummary::role, LeasePartySummary::validTo)
        .containsExactly(
            tuple(PERSON_A, PartyRole.MAIN_TENANT, null),
            tuple(9822L, PartyRole.CO_TENANT, LocalDate.of(2025, 3, 31)));
  }

  @Test
  @DisplayName("F-42: only lease units and condition periods intersecting the period, not cut")
  void leaseDetailsOnlyIntersectingParts() {
    LeaseDetails rent =
        leases
            .leaseDetailsOfProperty(
                9801, DateRange.of(LocalDate.of(2025, 7, 1), LocalDate.of(2025, 12, 31)))
            .get(0);

    assertThat(rent.leaseUnits())
        .as("garage given back on 30.06.")
        .extracting(LeaseUnitSummary::leaseUnitId)
        .containsExactly(9851L);
    assertThat(rent.conditionPeriods())
        .extracting(ConditionPeriodSummary::valid)
        .containsExactly(DateRange.from(LocalDate.of(2025, 3, 16)));
  }

  @Test
  @DisplayName("F-42: parts end with the lease; drafts and unknown properties give nothing")
  void leaseDetailsEdges() {
    LeaseDetails old = leases.leaseDetailsOfProperty(9802, DateRange.ofYear(2024)).get(0);
    assertThat(old.lease().id()).isEqualTo(OLD);
    assertThat(old.leaseUnits())
        .as("open-ended lease unit of an ended lease ends with the lease")
        .extracting(LeaseUnitSummary::active)
        .containsExactly(DateRange.of(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31)));
    assertThat(old.conditionPeriods())
        .as("open condition period of an ended lease ends with the lease")
        .extracting(ConditionPeriodSummary::valid, ConditionPeriodSummary::householdSize)
        .containsExactly(
            tuple(DateRange.of(LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31)), 1));

    assertThat(leases.leaseDetailsOfProperty(9802, DateRange.ofYear(2025)))
        .as("only the draft V-L-DRAFT holds a unit there in 2025")
        .isEmpty();
    assertThat(leases.leaseDetailsOfProperty(-1, DateRange.ofYear(2025))).isEmpty();
    assertThat(leases.leaseDetailsOfProperty(9801, DateRange.from(LocalDate.of(2030, 1, 1))))
        .as("open-ended period: only parts still running then")
        .singleElement()
        .satisfies(d -> {
          assertThat(d.leaseUnits())
              .extracting(LeaseUnitSummary::leaseUnitId)
              .containsExactly(9851L);
          assertThat(d.conditionPeriods())
              .extracting(ConditionPeriodSummary::conditionPeriodId)
              .containsExactly(9842L);
        });
  }

  @Test
  @DisplayName("F-36: lease units of a property in a settlement year, one row each with lease data")
  void leaseUnitsOfProperty() {
    List<LeaseUnitDetails> units = leases.leaseUnitsOfProperty(9801, DateRange.ofYear(2025));

    assertThat(units)
        .extracting(
            u -> u.leaseUnit().leaseUnitId(),
            u -> u.leaseUnit().leaseId(),
            LeaseUnitDetails::leaseNumber,
            LeaseUnitDetails::propertyId,
            u -> u.leaseUnit().rentalUnitId())
        .containsExactly(
            tuple(9851L, RENT, "V-L-RENT", 9801L, 9811L),
            tuple(GARAGE_LEASE_UNIT, RENT, "V-L-RENT", 9801L, 9812L));
    assertThat(units.get(0).parties())
        .extracting(LeasePartySummary::personId)
        .containsExactly(PERSON_A, 9822L);
    assertThat(units.get(0).activeIn(DateRange.ofYear(2025)))
        .as("open-ended lease unit, cut to the settlement year")
        .contains(DateRange.ofYear(2025));
    assertThat(units.get(1).activeIn(DateRange.ofYear(2025)))
        .as("garage given back on 30.06.")
        .contains(DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30)));
  }

  @Test
  @DisplayName("F-36: lease units end with the lease; drafts and unknown properties give nothing")
  void leaseUnitsOfPropertyEdges() {
    assertThat(leases.leaseUnitsOfProperty(9802, DateRange.ofYear(2024)))
        .singleElement()
        .satisfies(u -> {
          assertThat(u.leaseUnit().leaseUnitId()).isEqualTo(9854L);
          assertThat(u.leaseUnit().active())
              .as("open-ended lease unit of V-L-OLD ends with the lease")
              .isEqualTo(DateRange.ofYear(2024));
        });
    assertThat(leases.leaseUnitsOfProperty(9802, DateRange.ofYear(2025)))
        .as("only the draft holds a unit there in 2025")
        .isEmpty();
    assertThat(
            leases.leaseUnitsOfProperty(
                9801, DateRange.of(LocalDate.of(2025, 7, 1), LocalDate.of(2025, 12, 31))))
        .as("garage not in force in the second half year")
        .extracting(u -> u.leaseUnit().leaseUnitId())
        .containsExactly(9851L);
    assertThat(leases.leaseUnitsOfProperty(-1, DateRange.ofYear(2025))).isEmpty();
  }

  @Test
  @DisplayName("F-36: a lease unit is found by ID with its property and rental unit")
  void findLeaseUnit() {
    LeaseUnitDetails garage = leases.findLeaseUnit(GARAGE_LEASE_UNIT).orElseThrow();

    assertThat(garage.propertyId()).isEqualTo(9801L);
    assertThat(garage.leaseNumber()).isEqualTo("V-L-RENT");
    assertThat(garage.leaseUnit().rentalUnitId()).isEqualTo(9812L);
    assertThat(garage.leaseUnit().share()).isEqualByComparingTo("0.5");
    assertThat(garage.leaseUnit().active())
        .isEqualTo(DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30)));
    assertThat(garage.activeIn(DateRange.ofYear(2026))).as("not in force in 2026").isEmpty();
    assertThat(garage.parties()).extracting(LeasePartySummary::personId).contains(PERSON_A);

    assertThat(leases.findLeaseUnit(9854L).orElseThrow().leaseUnit().active())
        .as("limited to the lease term")
        .isEqualTo(DateRange.ofYear(2024));
    assertThat(leases.findLeaseUnit(9853L)).as("lease unit of a draft").isEmpty();
    assertThat(leases.findLeaseUnit(-1L)).isEmpty();
  }

  @Test
  @DisplayName("F-36: rows are ordered by rental unit, then start, not by lease unit ID")
  void leaseUnitsOfPropertyOrder() {
    // Lower lease unit ID than 9851/9852, on the garage after V-L-RENT's half gave it back.
    jdbc.update(
        "INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from)"
            + " OVERRIDING SYSTEM VALUE VALUES (9849, ?, 9812, 1, '2025-07-01')",
        RENT);

    assertThat(leases.leaseUnitsOfProperty(9801, DateRange.ofYear(2025)))
        .extracting(u -> u.leaseUnit().leaseUnitId())
        .containsExactly(9851L, GARAGE_LEASE_UNIT, 9849L);
  }

  @Test
  @DisplayName("F-36: a lease unit never in force within its lease's term is not found")
  void findLeaseUnitOutsideTerm() {
    // V-L-OLD ran in 2024; this lease unit lies entirely in 2023.
    jdbc.update(
        "INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " OVERRIDING SYSTEM VALUE VALUES (9848, ?, 9812, 0.5, '2023-01-01', '2023-12-31')",
        OLD);

    assertThat(leases.findLeaseUnit(9848L)).isEmpty();
  }

  @Test
  @DisplayName("F-23: rental units of a lease on a date, for the account page header")
  void rentalUnitIdsOnDate() {
    assertThat(leases.rentalUnitIdsOf(RENT, LocalDate.of(2025, 3, 1)))
        .containsExactly(9811L, 9812L);
    assertThat(leases.rentalUnitIdsOf(RENT, LocalDate.of(2025, 6, 30)))
        .as("last day of the garage")
        .containsExactly(9811L, 9812L);
    assertThat(leases.rentalUnitIdsOf(RENT, LocalDate.of(2025, 7, 1)))
        .as("garage given back")
        .containsExactly(9811L);
    assertThat(leases.rentalUnitIdsOf(DRAFT, LocalDate.of(2025, 3, 1))).isEmpty();
    assertThat(leases.rentalUnitIdsOf(-1, LocalDate.of(2025, 3, 1))).isEmpty();
  }

  @Test
  @DisplayName(
      "F-23: outside its units' validity a lease shows its last units, before the start its first")
  void rentalUnitIdsOutsideValidity() {
    // V-L-OLD also had the garage in the first half of 2024 only.
    jdbc.update(
        "INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " OVERRIDING SYSTEM VALUE VALUES (9848, ?, 9812, 0.5, '2024-01-01', '2024-06-30')",
        OLD);

    assertThat(leases.rentalUnitIdsOf(OLD, LocalDate.of(2026, 1, 1)))
        .as("ended lease: the units of its last day; the stored open end counts only in the term")
        .containsExactly(9813L);
    assertThat(leases.rentalUnitIdsOf(OLD, LocalDate.of(2023, 6, 1)))
        .as("before the start: the units of the first day")
        .containsExactly(9812L, 9813L);
    assertThat(leases.rentalUnitIdsOf(OLD, LocalDate.of(2024, 12, 31)))
        .as("last day of the term")
        .containsExactly(9813L);
    assertThat(leases.rentalUnitIdsOf(RENT, LocalDate.of(2024, 12, 31)))
        .containsExactly(9811L, 9812L);
  }

  @Test
  @DisplayName(
      "F-23: in a gap between units a lease shows the units before it; none within the term, none")
  void rentalUnitIdsInGap() {
    // Staggered units with a gap in April/May 2026; a second lease whose only unit lies outside
    // its term.
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (9834, 'V-L-GAP', 'RESIDENTIAL', '2026-01-01', NULL,"
            + " FALSE), (9835, 'V-L-NONE', 'RESIDENTIAL', '2026-01-01', '2026-12-31', FALSE)");
    jdbc.update(
        "INSERT INTO lease_unit (id, lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " OVERRIDING SYSTEM VALUE VALUES (9846, 9834, 9813, 1, '2026-01-01', '2026-03-31'),"
            + " (9847, 9834, 9812, 1, '2026-06-01', NULL),"
            + " (9848, 9835, 9812, 1, '2025-01-01', '2025-12-31')");

    assertThat(leases.rentalUnitIdsOf(9834, LocalDate.of(2026, 5, 31)))
        .as("the last day with a unit before the gap, although the next start is closer")
        .containsExactly(9813L);
    assertThat(leases.rentalUnitIdsOf(9834, LocalDate.of(2026, 6, 1))).containsExactly(9812L);
    assertThat(leases.rentalUnitIdsOf(9835, LocalDate.of(2026, 6, 1))).isEmpty();
  }

  private static List<Long> ours(List<LeaseSummary> found) {
    return found.stream().map(LeaseSummary::id).filter(id -> id >= 9831 && id <= 9833).toList();
  }
}

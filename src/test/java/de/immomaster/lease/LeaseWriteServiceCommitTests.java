package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;

/**
 * {@link LeaseWriteService} with a commit after every call, as in the application: version raises
 * and deferred constraints only happen at commit, which a {@code @Transactional} test never
 * reaches. Drafts only, so no {@link LeaseChangedEvent} starts other modules' listeners.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Sql("/lease/lease-write-commit.sql")
@Sql(
    scripts = "/lease/lease-write-commit-cleanup.sql",
    executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
@WithMockUser(roles = "CLERK")
class LeaseWriteServiceCommitTests {

  private static final LocalDate START = LocalDate.of(2027, 1, 1);

  @Autowired LeaseWriteService writes;
  @Autowired LeaseService leases;
  @Autowired JdbcTemplate jdbc;

  private static LeaseData garagesWithAdditionalRent(String rentFirst, String rentSecond) {
    return new LeaseData(
        LeaseType.GARAGE_PARKING,
        START,
        null,
        null,
        List.of(new LeasePartyData(8621L, PartyRole.MAIN_TENANT)),
        List.of(
            new LeaseUnitData(8611L, null, Money.of(rentFirst)),
            new LeaseUnitData(8612L, null, Money.of(rentSecond))),
        new ConditionData(
            Money.of("0"), Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("10")), 1));
  }

  private long committedVersion(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  @Test
  @DisplayName("F-85: the version returned after each save is the committed one")
  void returnedVersionIsCommittedVersion() {
    LeaseSaveResult first = writes.saveDraft(null, null, garagesWithAdditionalRent("45", "30"));
    long id = first.lease().id();
    assertThat(first.version()).isEqualTo(committedVersion(id));

    LeaseSaveResult second =
        writes.saveDraft(id, first.version(), garagesWithAdditionalRent("50", "30"));
    assertThat(second.version()).isEqualTo(committedVersion(id));

    LeaseSaveResult third =
        writes.saveDraft(id, second.version(), garagesWithAdditionalRent("55", "35"));
    assertThat(third.version()).isEqualTo(committedVersion(id)).isGreaterThan(second.version());
  }

  @Test
  @DisplayName(
      "F-10: additional rent on two units, replaced in a stored draft, survives the commit")
  void additionalRentOnTwoUnitsReplaced() {
    LeaseSaveResult first = writes.saveDraft(null, null, garagesWithAdditionalRent("45", "30"));
    long id = first.lease().id();

    writes.saveDraft(id, first.version(), garagesWithAdditionalRent("50", "35"));

    assertThat(
            jdbc.queryForList(
                "SELECT lu.rental_unit_id, rc.monthly_amount FROM rent_component rc"
                    + " JOIN condition_period cp ON cp.id = rc.condition_period_id"
                    + " JOIN lease_unit lu ON lu.id = rc.lease_unit_id"
                    + " WHERE cp.lease_id = ? ORDER BY lu.rental_unit_id",
                id))
        .extracting(r -> r.get("rental_unit_id"), r -> r.get("monthly_amount").toString())
        .containsExactly(tuple(8611L, "50.00"), tuple(8612L, "35.00"));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM condition_period WHERE lease_id = ?", Integer.class, id))
        .isEqualTo(1);
    assertThat(leases.findById(id).orElseThrow().draft()).isTrue();
    assertThat(leases.rentComponentsFor(id, YearMonth.of(2027, 1)))
        .as("drafts have no charges")
        .isEmpty();
  }
}

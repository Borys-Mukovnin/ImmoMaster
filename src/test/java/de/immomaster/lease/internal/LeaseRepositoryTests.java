package de.immomaster.lease.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.lease.DepositType;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.RentComponentType;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.hibernate.envers.AuditReaderFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mapping of the lease aggregate onto the baseline schema (B-4). Transactions are committed so that
 * Envers writes its revisions; every test uses its own lease number, property and units.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LeaseRepositoryTests {

  private static final LocalDate START = LocalDate.of(2025, 1, 1);

  @Autowired LeaseRepository leases;
  @Autowired TransactionTemplate transactions;
  @Autowired EntityManager entityManager;
  @Autowired JdbcTemplate jdbc;

  private long mainTenantId;
  private long coTenantId;
  private long apartmentId;
  private long garageId;

  @BeforeEach
  void setUp() {
    long propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Lease Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    apartmentId = insertUnit(propertyId, "EG_L", "APARTMENT", "80.00");
    garageId = insertUnit(propertyId, "G1", "GARAGE", null);
    mainTenantId = insertPerson("Mustermann");
    coTenantId = insertPerson("Musterfrau");
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("F-10, F-11, F-12, F-14: a full lease graph is saved and loaded through the lease")
  void savesAndLoadsFullLeaseGraph() {
    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());

    transactions.executeWithoutResult(status -> {
      Lease lease = leases.findById(leaseId).orElseThrow();
      assertThat(lease.getLeaseType()).isEqualTo(LeaseType.RESIDENTIAL);
      assertThat(lease.getEndDate()).isNull();
      assertThat(lease.getNoticePeriodMonths()).isEqualTo(3);
      assertThat(lease.isDraft()).isTrue();

      assertThat(lease.getParties())
          .extracting(LeaseParty::getPersonId, LeaseParty::getPartyRole)
          .containsExactlyInAnyOrder(
              org.assertj.core.groups.Tuple.tuple(mainTenantId, PartyRole.MAIN_TENANT),
              org.assertj.core.groups.Tuple.tuple(coTenantId, PartyRole.CO_TENANT));
      assertThat(lease.getLeaseUnits())
          .extracting(LeaseUnit::getRentalUnitId)
          .containsExactlyInAnyOrder(apartmentId, garageId);
      assertThat(lease.getLeaseUnits())
          .allSatisfy(u -> assertThat(u.getShare()).isEqualByComparingTo(BigDecimal.ONE));

      ConditionPeriod period = lease.getConditionPeriods().getFirst();
      assertThat(period.getHouseholdSize()).isEqualTo(2);
      assertThat(period.getRentComponents())
          .extracting(RentComponent::getComponentType, RentComponent::getMonthlyAmount)
          .containsExactlyInAnyOrder(
              org.assertj.core.groups.Tuple.tuple(RentComponentType.BASE_RENT, Money.of("650.00")),
              org.assertj.core.groups.Tuple.tuple(
                  RentComponentType.ADDITIONAL_RENT, Money.of("45.00")),
              org.assertj.core.groups.Tuple.tuple(
                  RentComponentType.PREPAYMENT_OPERATING, Money.of("180.00")),
              org.assertj.core.groups.Tuple.tuple(
                  RentComponentType.PREPAYMENT_HEATING, Money.of("95.00")));
      RentComponent garageRent =
          period.getRentComponents().stream()
              .filter(c -> c.getComponentType() == RentComponentType.ADDITIONAL_RENT)
              .findFirst()
              .orElseThrow();
      assertThat(garageRent.getLeaseUnit().getRentalUnitId()).isEqualTo(garageId);

      Deposit deposit = lease.getDeposits().getFirst();
      assertThat(deposit.getDepositType()).isEqualTo(DepositType.CASH);
      assertThat(deposit.getAmount()).isEqualTo(Money.of("1950.00"));
      assertThat(deposit.getPayments())
          .extracting(DepositPayment::getAmount)
          .containsExactly(Money.of("650.00"), Money.of("650.00"));
    });
  }

  @Test
  @DisplayName("F-81: saving a lease writes one Envers revision with the acting user for all parts")
  void writesEnversRevisionForWholeGraph() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "clerk1", null, List.of(new SimpleGrantedAuthority("ROLE_CLERK"))));

    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());

    List<Number> revisions =
        transactions.execute(
            status -> AuditReaderFactory.get(entityManager).getRevisions(Lease.class, leaseId));
    assertThat(revisions).hasSize(1);
    int rev = revisions.getFirst().intValue();
    assertThat(jdbc.queryForObject("SELECT username FROM revinfo WHERE rev = ?", String.class, rev))
        .isEqualTo("clerk1");
    assertThat(countAud("lease_party_aud", "lease_id", leaseId, rev)).isEqualTo(2);
    assertThat(countAud("lease_unit_aud", "lease_id", leaseId, rev)).isEqualTo(2);
    assertThat(countAud("condition_period_aud", "lease_id", leaseId, rev)).isEqualTo(1);
    assertThat(countAud("deposit_aud", "lease_id", leaseId, rev)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM rent_component_aud WHERE rev = ?", Integer.class, rev))
        .isEqualTo(4);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM deposit_payment_aud WHERE rev = ?", Integer.class, rev))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "SELECT created_by FROM lease_aud WHERE id = ? AND rev = ?",
                String.class,
                leaseId,
                rev))
        .isEqualTo("clerk1");
  }

  @Test
  @DisplayName("F-81: audit columns are filled on insert and update")
  void fillsAuditColumns() {
    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());
    transactions.executeWithoutResult(
        status -> leases.findById(leaseId).orElseThrow().finishDraft());

    Lease lease = leases.findById(leaseId).orElseThrow();
    assertThat(lease.getCreatedAt()).isNotNull();
    assertThat(lease.getCreatedBy()).isEqualTo("system");
    assertThat(lease.getModifiedAt()).isAfterOrEqualTo(lease.getCreatedAt());
    assertThat(lease.getModifiedBy()).isEqualTo("system");
    assertThat(lease.getVersion()).isEqualTo(1);
  }

  @Test
  @DisplayName("F-85: saving a stale copy of a lease is rejected (optimistic locking)")
  void rejectsStaleUpdate() {
    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());
    Lease staleCopy = leases.findById(leaseId).orElseThrow();
    transactions.executeWithoutResult(
        status -> leases.findById(leaseId).orElseThrow().finishDraft());

    staleCopy.finishDraft();
    assertThatThrownBy(() -> transactions.executeWithoutResult(status -> leases.save(staleCopy)))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("F-85, F-11: changing only parts raises the lease version, so a stale lease fails")
  void changeOfPartsLocksWholeLease() {
    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());
    Lease staleCopy = leases.findById(leaseId).orElseThrow();

    // F-11: end the first condition period and start the next one in the same transaction
    // (the overlap constraint is deferred to commit).
    transactions.executeWithoutResult(status -> {
      Lease lease = leases.findForChangeById(leaseId).orElseThrow();
      lease.getConditionPeriods().getFirst().endOn(LocalDate.of(2025, 6, 30));
      lease
          .addConditionPeriod(
              new ConditionPeriod(LocalDate.of(2025, 7, 1), null, 3, "HOUSEHOLD_SIZE"))
          .addRentComponent(
              new RentComponent(RentComponentType.BASE_RENT, Money.of("680.00"), null));
    });

    assertThat(leases.findById(leaseId).orElseThrow().getVersion())
        .isEqualTo(staleCopy.getVersion() + 1);
    staleCopy.finishDraft();
    assertThatThrownBy(() -> transactions.executeWithoutResult(status -> leases.save(staleCopy)))
        .isInstanceOf(ObjectOptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("F-85, F-14: changing only a field of an existing part raises the lease version")
  void changeOfPartFieldRaisesLeaseVersion() {
    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());

    transactions.executeWithoutResult(status ->
        leases
            .findForChangeById(leaseId)
            .orElseThrow()
            .getDeposits()
            .getFirst()
            .recordRefund(LocalDate.of(2027, 1, 15), Money.of("1800.00"), "Nebenkosten 150 €"));

    transactions.executeWithoutResult(status -> {
      Lease lease = leases.findById(leaseId).orElseThrow();
      assertThat(lease.getVersion()).isEqualTo(1);
      Deposit deposit = lease.getDeposits().getFirst();
      assertThat(deposit.getRefundDate()).isEqualTo(LocalDate.of(2027, 1, 15));
      assertThat(deposit.getRefundAmount()).isEqualTo(Money.of("1800.00"));
      assertThat(deposit.getOffsetNote()).isEqualTo("Nebenkosten 150 €");
    });
  }

  @Test
  @DisplayName("F-10, F-11: end date, partial share and utilities prepayment are stored")
  void storesEndDatePartialShareAndUtilities() {
    Lease lease =
        new Lease(
            "MV-" + UUID.randomUUID().toString().substring(0, 8),
            LeaseType.GARAGE_PARKING,
            START,
            LocalDate.of(2026, 12, 31),
            1);
    lease.addParty(new LeaseParty(mainTenantId, PartyRole.MAIN_TENANT, START, null));
    lease.addLeaseUnit(new LeaseUnit(garageId, new BigDecimal("0.5000"), START, null));
    lease
        .addConditionPeriod(new ConditionPeriod(START, null, 1, "NEW"))
        .addRentComponent(
            new RentComponent(RentComponentType.PREPAYMENT_UTILITIES, Money.of("12.50"), null));
    long leaseId = transactions.execute(status -> leases.save(lease).getId());

    transactions.executeWithoutResult(status -> {
      Lease loaded = leases.findById(leaseId).orElseThrow();
      assertThat(loaded.getEndDate()).isEqualTo(LocalDate.of(2026, 12, 31));
      assertThat(loaded.getLeaseUnits().getFirst().getShare())
          .isEqualByComparingTo(new BigDecimal("0.5"));
      assertThat(
              loaded
                  .getConditionPeriods()
                  .getFirst()
                  .getRentComponents()
                  .getFirst()
                  .getComponentType())
          .isEqualTo(RentComponentType.PREPAYMENT_UTILITIES);
    });
  }

  @Test
  @DisplayName("R-12: amounts with more than two decimals are rejected, not silently rounded")
  void rejectsUnroundedAmounts() {
    assertThatThrownBy(
            () -> new RentComponent(RentComponentType.BASE_RENT, Money.of("650.005"), null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Deposit(DepositType.CASH, Money.of("1.001")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new Deposit(DepositType.CASH, Money.of("1950.000")).getAmount())
        .isEqualTo(Money.of("1950.000"));
  }

  @Test
  @DisplayName("F-11: a rent component cannot reference a lease unit of another lease")
  void rejectsLeaseUnitOfOtherLease() {
    LeaseUnit foreignUnit = fullLease().getLeaseUnits().getFirst();
    ConditionPeriod period = fullLease().getConditionPeriods().getFirst();

    assertThatThrownBy(() ->
            period.addRentComponent(
                new RentComponent(
                    RentComponentType.ADDITIONAL_RENT, Money.of("10.00"), foreignUnit)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-81: anonymous users are recorded as system, like the Envers revision user")
  void recordsAnonymousAsSystem() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

    long leaseId = transactions.execute(status -> leases.save(fullLease()).getId());

    assertThat(leases.findById(leaseId).orElseThrow().getCreatedBy()).isEqualTo("system");
  }

  private Lease fullLease() {
    Lease lease =
        new Lease(
            "MV-" + UUID.randomUUID().toString().substring(0, 8),
            LeaseType.RESIDENTIAL,
            START,
            null,
            3);
    lease.addParty(new LeaseParty(mainTenantId, PartyRole.MAIN_TENANT, START, null));
    lease.addParty(new LeaseParty(coTenantId, PartyRole.CO_TENANT, START, null));
    lease.addLeaseUnit(new LeaseUnit(apartmentId, BigDecimal.ONE, START, null));
    LeaseUnit garage = lease.addLeaseUnit(new LeaseUnit(garageId, BigDecimal.ONE, START, null));
    ConditionPeriod period = lease.addConditionPeriod(new ConditionPeriod(START, null, 2, "NEW"));
    period.addRentComponent(
        new RentComponent(RentComponentType.BASE_RENT, Money.of("650.00"), null));
    period.addRentComponent(
        new RentComponent(RentComponentType.ADDITIONAL_RENT, Money.of("45.00"), garage));
    period.addRentComponent(
        new RentComponent(RentComponentType.PREPAYMENT_OPERATING, Money.of("180.00"), null));
    period.addRentComponent(
        new RentComponent(RentComponentType.PREPAYMENT_HEATING, Money.of("95.00"), null));
    Deposit deposit = lease.addDeposit(new Deposit(DepositType.CASH, Money.of("1950.00")));
    deposit.addPayment(new DepositPayment(START, Money.of("650.00")));
    deposit.addPayment(new DepositPayment(START.plusMonths(1), Money.of("650.00")));
    return lease;
  }

  private int countAud(String table, String fkColumn, long fk, int rev) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE " + fkColumn + " = ? AND rev = ?",
        Integer.class,
        fk,
        rev);
  }

  private long insertUnit(long propertyId, String code, String type, String livingArea) {
    return jdbc.queryForObject(
        "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
            + " VALUES (?, ?, ?, CAST(? AS NUMERIC)) RETURNING id",
        Long.class,
        propertyId,
        code,
        type,
        livingArea);
  }

  private long insertPerson(String lastName) {
    return jdbc.queryForObject(
        "INSERT INTO person (last_name) VALUES (?) RETURNING id", Long.class, lastName);
  }
}

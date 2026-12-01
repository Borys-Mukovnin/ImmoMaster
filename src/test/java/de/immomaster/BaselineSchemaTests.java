package de.immomaster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * B-4: the baseline Flyway schema (spec 2.3) applies to an empty database and enforces the
 * constraints the spec places in the database. Each test runs in a rolled-back transaction;
 * deferred constraints are switched to immediate so they fire inside it.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class BaselineSchemaTests {

  @Autowired JdbcTemplate jdbc;

  private long propertyId;
  private long unitId;

  @BeforeEach
  void setUp() {
    jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    unitId = insertUnit("EG_L", "APARTMENT", "80.00");
  }

  @Test
  @DisplayName("2.3: seed data contains BetrKV cost types 1-17 and the seven allocation keys")
  void seedsReferenceData() {
    assertThat(jdbc.queryForObject("SELECT count(*) FROM cost_type", Integer.class)).isEqualTo(17);
    assertThat(jdbc.queryForList("SELECT code FROM allocation_key ORDER BY code", String.class))
        .containsExactly("AGT", "AWE", "FEST", "MSE", "NHN", "PNZ", "WVZ");
    assertThat(
            jdbc.queryForObject(
                "SELECT param_value FROM system_parameter WHERE param_key = 'ledger.allocation-order'",
                String.class))
        .startsWith("PREPAYMENT_OPERATING");
  }

  @Test
  @DisplayName("BR-07: heating consumption share must be between 50 and 70 percent")
  void rejectsHeatingConsumptionShareOutsideRange() {
    jdbc.update("UPDATE property SET heating_consumption_share = 50 WHERE id = ?", propertyId);
    assertThatThrownBy(() ->
            jdbc.update(
                "UPDATE property SET heating_consumption_share = 71 WHERE id = ?", propertyId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-02: unit code is unique per property")
  void rejectsDuplicateUnitCode() {
    assertThatThrownBy(() -> insertUnit("EG_L", "GARAGE", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-02: apartments need a living area, other unit types do not")
  void requiresLivingAreaForApartments() {
    insertUnit("G1", "GARAGE", null);
    assertThatThrownBy(() -> insertUnit("OG", "APARTMENT", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-10: lease end must not be before its start")
  void rejectsLeaseEndingBeforeStart() {
    assertThatThrownBy(() -> insertLease("V-1", "2025-05-01", "2025-04-30"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-16: overlapping full-share occupancies of one unit are rejected")
  void rejectsOverlappingFullShareOccupancy() {
    long first = insertLease("V-1", "2025-01-01", null);
    long second = insertLease("V-2", "2025-06-01", null);
    insertLeaseUnit(first, "1", "2025-01-01", null);

    assertThatThrownBy(() -> insertLeaseUnit(second, "1", "2025-06-01", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-16: consecutive occupancies and partial shares are allowed")
  void allowsConsecutiveAndPartialOccupancy() {
    long first = insertLease("V-1", "2025-01-01", "2025-05-31");
    long second = insertLease("V-2", "2025-06-01", null);
    insertLeaseUnit(first, "1", "2025-01-01", "2025-05-31");
    insertLeaseUnit(second, "1", "2025-06-01", null);

    long garage = insertUnit("G1", "GARAGE", null);
    insertLeaseUnitFor(first, garage, "0.5", "2025-01-01", null);
    insertLeaseUnitFor(second, garage, "0.5", "2025-06-01", null);
  }

  @Test
  @DisplayName("F-10: lease unit share must be greater than 0")
  void rejectsZeroShare() {
    long lease = insertLease("V-1", "2025-01-01", null);
    assertThatThrownBy(() -> insertLeaseUnit(lease, "0", "2025-01-01", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-10: lease unit share must be at most 1")
  void rejectsShareAboveOne() {
    long lease = insertLease("V-1", "2025-01-01", null);
    assertThatThrownBy(() -> insertLeaseUnit(lease, "1.0001", "2025-01-01", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("BR-04: condition periods of one lease must not overlap")
  void rejectsOverlappingConditionPeriods() {
    long lease = insertLease("V-1", "2025-01-01", null);
    insertConditionPeriod(lease, "2025-01-01", "2025-06-30");
    insertConditionPeriod(lease, "2025-07-01", null);

    assertThatThrownBy(() -> insertConditionPeriod(lease, "2025-06-30", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("2.3.1: only one MONTHLY charge per lease, month and type; corrections may repeat")
  void enforcesChargeUniquenessForMonthlyOrigin() {
    long lease = insertLease("V-1", "2025-01-01", null);
    insertCharge(lease, "MONTHLY", "500.00");
    insertCharge(lease, "CORRECTION", "20.00");
    insertCharge(lease, "CORRECTION", "-5.00");

    assertThatThrownBy(() -> insertCharge(lease, "MONTHLY", "500.00"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-37: degree-day factor is unique per validity year and month")
  void rejectsDuplicateDegreeDayMonth() {
    String sql =
        "INSERT INTO degree_day_factor (valid_from_year, month, per_mille) VALUES (2025, 1, 170)";
    jdbc.update(sql);
    assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("2.3.2: one settlement period per property and year")
  void rejectsDuplicateSettlementPeriod() {
    String sql =
        "INSERT INTO settlement_period (property_id, year, period_start, period_end)"
            + " VALUES (?, 2025, DATE '2025-01-01', DATE '2025-12-31')";
    jdbc.update(sql, propertyId);
    assertThatThrownBy(() -> jdbc.update(sql, propertyId))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private long insertUnit(String code, String type, String livingArea) {
    return jdbc.queryForObject(
        "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
            + " VALUES (?, ?, ?, CAST(? AS NUMERIC)) RETURNING id",
        Long.class,
        propertyId,
        code,
        type,
        livingArea);
  }

  private long insertLease(String number, String start, String end) {
    return jdbc.queryForObject(
        "INSERT INTO lease (lease_number, lease_type, start_date, end_date)"
            + " VALUES (?, 'RESIDENTIAL', CAST(? AS DATE), CAST(? AS DATE)) RETURNING id",
        Long.class,
        number,
        start,
        end);
  }

  private void insertLeaseUnit(long leaseId, String share, String from, String to) {
    insertLeaseUnitFor(leaseId, unitId, share, from, to);
  }

  private void insertLeaseUnitFor(
      long leaseId, long rentalUnitId, String share, String from, String to) {
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " VALUES (?, ?, CAST(? AS NUMERIC), CAST(? AS DATE), CAST(? AS DATE))",
        leaseId,
        rentalUnitId,
        share,
        from,
        to);
  }

  private void insertConditionPeriod(long leaseId, String from, String to) {
    jdbc.update(
        "INSERT INTO condition_period (lease_id, valid_from, valid_to, household_size, change_reason)"
            + " VALUES (?, CAST(? AS DATE), CAST(? AS DATE), 1, 'NEW')",
        leaseId,
        from,
        to);
  }

  private void insertCharge(long leaseId, String origin, String amount) {
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)"
            + " VALUES (?, DATE '2025-03-01', DATE '2025-03-05', 'BASE_RENT', CAST(? AS NUMERIC), ?)",
        leaseId,
        amount,
        origin);
  }
}

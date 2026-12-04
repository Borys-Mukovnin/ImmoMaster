package de.immomaster.admin;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;

/** Inserts synthetic former tenants for the deletion run tests (F-82). Rolled back by the tests. */
public class DeletionTestData {

  private final JdbcTemplate jdbc;

  public DeletionTestData(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public long property(String name) {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES (?, 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
        Long.class,
        name);
  }

  public long person(String lastName) {
    return jdbc.queryForObject(
        "INSERT INTO person (last_name) VALUES (?) RETURNING id", Long.class, lastName);
  }

  /** A lease of its own rental unit with the given parties for the whole term. */
  public long lease(
      long propertyId, String number, LocalDate start, LocalDate end, long... personIds) {
    long unitId =
        jdbc.queryForObject(
            "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
                + " VALUES (?, ?, 'APARTMENT', 70) RETURNING id",
            Long.class,
            propertyId,
            number);
    long leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date, end_date, draft)"
                + " VALUES (?, 'RESIDENTIAL', ?, ?, FALSE) RETURNING id",
            Long.class,
            number,
            start,
            end);
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " VALUES (?, ?, 1, ?, ?)",
        leaseId,
        unitId,
        start,
        end);
    for (int i = 0; i < personIds.length; i++) {
      jdbc.update(
          "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to)"
              + " VALUES (?, ?, ?, ?, ?)",
          leaseId,
          personIds[i],
          i == 0 ? "MAIN_TENANT" : "CO_TENANT",
          start,
          end);
    }
    return leaseId;
  }

  /** A settlement period for a calendar year. */
  public void period(long propertyId, int year, String status, String releasedAt) {
    jdbc.update(
        "INSERT INTO settlement_period"
            + " (property_id, year, period_start, period_end, status, released_at)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        propertyId,
        year,
        LocalDate.of(year, 1, 1),
        LocalDate.of(year, 12, 31),
        status,
        releasedAt == null ? null : Timestamp.from(Instant.parse(releasedAt)));
  }

  /** The settlement result of a lease; {@code pdfPath} null = its letter was not created. */
  public void partySettlement(long propertyId, int year, long leaseId, String pdfPath) {
    jdbc.update(
        "INSERT INTO party_settlement (settlement_period_id, lease_id, usage_from, usage_to,"
            + " usage_days, cost_share, prepayment_paid, prepayment_due, balance, pdf_path,"
            + " letter_version)"
            + " SELECT id, ?, period_start, period_start + 180, 181, 500, 500, 500, 0, ?, ?"
            + " FROM settlement_period WHERE property_id = ? AND year = ?",
        leaseId,
        pdfPath,
        pdfPath == null ? null : 1,
        propertyId,
        year);
    jdbc.update(
        "UPDATE settlement_period SET release_number = 1 WHERE property_id = ? AND year = ?",
        propertyId,
        year);
  }

  public void charge(long leaseId, LocalDate dueDate, String amount) {
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)"
            + " VALUES (?, ?, ?, 'BASE_RENT', ?, 'MONTHLY')",
        leaseId,
        dueDate.withDayOfMonth(1),
        dueDate,
        new BigDecimal(amount));
  }

  public void payment(long leaseId, LocalDate date, String amount) {
    jdbc.update(
        "INSERT INTO payment (lease_id, payment_date, amount) VALUES (?, ?, ?)",
        leaseId,
        date,
        new BigDecimal(amount));
  }
}

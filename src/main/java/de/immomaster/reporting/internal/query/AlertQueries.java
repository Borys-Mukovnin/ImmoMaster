package de.immomaster.reporting.internal.query;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Read-only queries for the alert sources (overview §3: reporting may read across tables). */
@Repository
@Transactional(readOnly = true)
public class AlertQueries {

  private final NamedParameterJdbcTemplate jdbc;

  AlertQueries(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Non-draft, not anonymized leases whose end date lies within {@code [from, to]}, with the codes
   * of the units they hold on their last day. If they hold none then (all lease units ended
   * earlier), the units held last are used, so such a lease still raises its alert. A lease with
   * units in two properties appears once per property.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @param from first end date that counts (inclusive), usually the reference date
   * @param to last end date that counts (inclusive)
   * @return ordered by end date, then lease number
   */
  public List<EndingLease> leasesEndingBetween(Long propertyId, LocalDate from, LocalDate to) {
    String sql =
        "SELECT l.id, l.lease_number, l.end_date, ru.property_id,"
            + " string_agg(ru.code, ', ' ORDER BY ru.code) AS unit_codes"
            + " FROM lease l"
            + " JOIN lease_unit lu ON lu.lease_id = l.id"
            + " JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + " WHERE l.draft = FALSE AND l.anonymized_on IS NULL"
            + " AND l.end_date BETWEEN :from AND :to"
            + " AND lu.valid_from <= l.end_date"
            + " AND (lu.valid_to IS NULL OR lu.valid_to >= l.end_date"
            + "   OR (NOT EXISTS (SELECT 1 FROM lease_unit x WHERE x.lease_id = l.id"
            + "       AND (x.valid_to IS NULL OR x.valid_to >= l.end_date))"
            + "     AND lu.valid_to = (SELECT max(x.valid_to) FROM lease_unit x"
            + "       WHERE x.lease_id = l.id)))"
            + " AND "
            + PropertyScope.FILTER
            + " GROUP BY l.id, l.lease_number, l.end_date, ru.property_id"
            + " ORDER BY l.end_date, l.lease_number, ru.property_id";
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("propertyId", propertyId, Types.BIGINT)
            .addValue("from", from)
            .addValue("to", to);
    return jdbc.query(
        sql,
        params,
        (rs, i) ->
            new EndingLease(
                rs.getLong("id"),
                rs.getString("lease_number"),
                rs.getObject("end_date", LocalDate.class),
                rs.getLong("property_id"),
                rs.getString("unit_codes")));
  }

  /**
   * Payments not assigned to any lease (F-21, "nicht zugeordnet") that arrived on or before the
   * reference date. The payer's IBAN is not read: alert texts must not show it (3.6).
   *
   * @param referenceDate the reference date
   * @return ordered by payment date, then ID
   */
  public List<UnassignedPayment> unassignedPayments(LocalDate referenceDate) {
    String sql =
        "SELECT id, payment_date, amount, remittance_info FROM payment"
            + " WHERE lease_id IS NULL AND payment_date <= :referenceDate"
            + " ORDER BY payment_date, id";
    return jdbc.query(
        sql,
        new MapSqlParameterSource("referenceDate", referenceDate),
        (rs, i) ->
            new UnassignedPayment(
                rs.getLong("id"),
                rs.getObject("payment_date", LocalDate.class),
                rs.getBigDecimal("amount"),
                rs.getString("remittance_info")));
  }

  /**
   * Deletion runs (F-82, 3.7) that wait for the administrator's confirmation, detected on or before
   * the reference date (German time).
   *
   * @param referenceDate the reference date
   * @return ordered by detection, then ID
   */
  public List<ProposedDeletionRun> proposedDeletionRuns(LocalDate referenceDate) {
    String detectedOn = "CAST(detected_at AT TIME ZONE 'Europe/Berlin' AS DATE)";
    String sql =
        "SELECT id, "
            + detectedOn
            + " AS detected_on, affected_count FROM deletion_run"
            + " WHERE status = 'PROPOSED' AND affected_count > 0 AND "
            + detectedOn
            + " <= :referenceDate"
            + " ORDER BY detected_at, id";
    return jdbc.query(
        sql,
        new MapSqlParameterSource("referenceDate", referenceDate),
        (rs, i) ->
            new ProposedDeletionRun(
                rs.getLong("id"),
                rs.getObject("detected_on", LocalDate.class),
                rs.getInt("affected_count")));
  }

  /** A lease that ends soon, per property. */
  public record EndingLease(
      long leaseId, String leaseNumber, LocalDate endDate, long propertyId, String unitCodes) {}

  /** A payment nobody has assigned to a lease yet. */
  public record UnassignedPayment(
      long paymentId, LocalDate paymentDate, BigDecimal amount, String remittanceInfo) {}

  /** A deletion run waiting for confirmation. */
  public record ProposedDeletionRun(long runId, LocalDate detectedOn, int affectedCount) {}
}

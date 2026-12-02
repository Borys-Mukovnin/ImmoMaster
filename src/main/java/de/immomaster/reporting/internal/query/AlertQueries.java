package de.immomaster.reporting.internal.query;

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

  /** A lease that ends soon, per property. */
  public record EndingLease(
      long leaseId, String leaseNumber, LocalDate endDate, long propertyId, String unitCodes) {}
}

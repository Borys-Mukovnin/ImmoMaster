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
   * Non-draft, not anonymized leases whose end date lies within {@code [from, to]} (both
   * inclusive), with the codes of the units they hold on their last day. A lease with units in two
   * properties appears once per property.
   *
   * @param propertyId the property, {@code null} for all active properties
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
            + " AND (lu.valid_to IS NULL OR lu.valid_to >= l.end_date)"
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

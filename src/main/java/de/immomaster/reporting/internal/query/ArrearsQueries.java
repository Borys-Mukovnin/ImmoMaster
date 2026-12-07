package de.immomaster.reporting.internal.query;

import java.sql.Types;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only queries for the arrears list (F-61): which properties to ask the ledger about, and how
 * to label a lease (overview §3: reporting may read across tables). The amounts come from the
 * ledger.
 */
@Repository
@Transactional(readOnly = true)
public class ArrearsQueries {

  /** "First Last", or just the last name (e.g. a community of heirs) without a first name. */
  private static final String PERSON_NAME =
      "trim(COALESCE(p.first_name || ' ', '') || p.last_name)";

  private final NamedParameterJdbcTemplate jdbc;

  ArrearsQueries(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * The properties in scope.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @return just {@code propertyId} if given (even a deactivated one: the user chose it), otherwise
   *     the IDs of all active properties, ascending
   */
  public List<Long> propertyIds(Long propertyId) {
    if (propertyId != null) {
      return List.of(propertyId);
    }
    return jdbc.queryForList(
        "SELECT id FROM property WHERE active ORDER BY id", Map.of(), Long.class);
  }

  /**
   * Lease number, main tenants and units of leases, as of the reference date or the lease end if
   * that is earlier. A lease may have days without a main tenant (decision
   * 2026-12-03-lease-party-changes): then the co-tenants on that day are named. Without any party
   * or unit on that day (e.g. all given back earlier), the main tenants or units of the last day
   * they had are used. If none of them has ended either (e.g. only one that starts later), the name
   * or the unit codes are empty.
   *
   * @param leaseIds the leases
   * @param referenceDate the reference date
   * @return by lease ID; leases that don't exist are missing
   */
  public Map<Long, LeaseLabel> leaseLabels(Collection<Long> leaseIds, LocalDate referenceDate) {
    if (leaseIds.isEmpty()) {
      return Map.of();
    }
    String sql =
        "SELECT l.id, l.lease_number, l.end_date,"
            + " COALESCE("
            + "  (SELECT string_agg("
            + PERSON_NAME
            + ", ', ' ORDER BY lp.valid_from, p.id)"
            + "   FROM lease_party lp JOIN person p ON p.id = lp.person_id"
            + "   WHERE lp.lease_id = l.id AND lp.party_role = 'MAIN_TENANT'"
            + "   AND lp.valid_from <= x.day AND (lp.valid_to IS NULL OR lp.valid_to >= x.day)),"
            + "  (SELECT string_agg("
            + PERSON_NAME
            + ", ', ' ORDER BY lp.valid_from, p.id)"
            + "   FROM lease_party lp JOIN person p ON p.id = lp.person_id"
            + "   WHERE lp.lease_id = l.id AND lp.party_role = 'CO_TENANT'"
            + "   AND lp.valid_from <= x.day AND (lp.valid_to IS NULL OR lp.valid_to >= x.day)),"
            + "  (SELECT string_agg("
            + PERSON_NAME
            + ", ', ' ORDER BY lp.valid_from, p.id)"
            + "   FROM lease_party lp JOIN person p ON p.id = lp.person_id"
            + "   WHERE lp.lease_id = l.id AND lp.party_role = 'MAIN_TENANT'"
            + "   AND lp.valid_to = (SELECT max(y.valid_to) FROM lease_party y"
            + "     WHERE y.lease_id = l.id AND y.party_role = 'MAIN_TENANT')),"
            + "  '') AS party_name,"
            + " COALESCE("
            + "  (SELECT string_agg(ru.code, ', ' ORDER BY ru.code)"
            + "   FROM lease_unit lu JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + "   WHERE lu.lease_id = l.id"
            + "   AND lu.valid_from <= x.day AND (lu.valid_to IS NULL OR lu.valid_to >= x.day)),"
            + "  (SELECT string_agg(ru.code, ', ' ORDER BY ru.code)"
            + "   FROM lease_unit lu JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + "   WHERE lu.lease_id = l.id AND lu.valid_to = (SELECT max(y.valid_to)"
            + "     FROM lease_unit y WHERE y.lease_id = l.id)),"
            + "  '') AS unit_codes"
            + " FROM lease l"
            + " CROSS JOIN LATERAL (SELECT LEAST(CAST(:referenceDate AS DATE),"
            + "   COALESCE(l.end_date, CAST(:referenceDate AS DATE))) AS day) x"
            + " WHERE l.id IN (:leaseIds)";
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("leaseIds", leaseIds)
            .addValue("referenceDate", referenceDate, Types.DATE);
    return jdbc
        .query(
            sql,
            params,
            (rs, i) ->
                new LeaseLabel(
                    rs.getLong("id"),
                    rs.getString("lease_number"),
                    rs.getObject("end_date", LocalDate.class),
                    rs.getString("party_name"),
                    rs.getString("unit_codes")))
        .stream()
        .collect(Collectors.toMap(LeaseLabel::leaseId, Function.identity()));
  }

  /**
   * How a lease is shown in the arrears list.
   *
   * @param endDate the lease end, {@code null} = open-ended
   * @param partyName the main tenants, comma-separated; empty if the lease has none
   * @param unitCodes the unit codes, comma-separated; empty if the lease has none
   */
  public record LeaseLabel(
      long leaseId, String leaseNumber, LocalDate endDate, String partyName, String unitCodes) {}
}

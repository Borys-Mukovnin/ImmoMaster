package de.immomaster.reporting.internal.query;

import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only queries across masterdata and lease tables for the dashboard (F-60). Allowed for
 * reporting only (overview §3); nothing here writes.
 */
@Repository
@Transactional(readOnly = true)
public class DashboardQueries {

  /** Leases that count on a date: not a draft, started, not ended. */
  private static final String ACTIVE_LEASE =
      "l.draft = FALSE AND l.start_date <= :date AND (l.end_date IS NULL OR l.end_date >= :date)";

  /**
   * One property if an ID is given (even a deactivated one: the user chose it), otherwise all
   * <em>active</em> properties. A deactivated (e.g. sold) property no longer counts in "all"
   * (F-01).
   */
  private static final String PROPERTY_FILTER =
      "(ru.property_id = :propertyId OR (CAST(:propertyId AS BIGINT) IS NULL"
          + " AND EXISTS (SELECT 1 FROM property p WHERE p.id = ru.property_id AND p.active)))";

  /** Unit is part of the stock on the date (rentable from/until, F-02). */
  private static final String RENTABLE =
      "(ru.rentable_from IS NULL OR ru.rentable_from <= :date)"
          + " AND (ru.rentable_until IS NULL OR ru.rentable_until >= :date)";

  private final NamedParameterJdbcTemplate jdbc;

  public DashboardQueries(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Units in stock on the date (within rentable from/until). Blocked units are included; without an
   * occupancy they count as vacant.
   */
  public List<UnitRow> unitsInStock(Long propertyId, LocalDate date) {
    String sql =
        "SELECT ru.id, ru.unit_type, ru.living_area FROM rental_unit ru"
            + " WHERE "
            + PROPERTY_FILTER
            + " AND "
            + RENTABLE;
    return jdbc.query(
        sql,
        params(propertyId).addValue("date", date),
        (rs, i) ->
            new UnitRow(
                rs.getLong("id"),
                UnitType.valueOf(rs.getString("unit_type")),
                rs.getBigDecimal("living_area")));
  }

  /**
   * Lease units valid on the date that belong to active leases. Not limited to units in stock: a
   * lease and its rent count while the contract runs (as in the ledger); a unit outside its
   * rentable period only drops out of the area and vacancy figures.
   */
  public List<OccupancyRow> occupancies(Long propertyId, LocalDate date) {
    String sql =
        "SELECT l.id AS lease_id, l.lease_type, lu.rental_unit_id, lu.share"
            + " FROM lease_unit lu"
            + " JOIN lease l ON l.id = lu.lease_id"
            + " JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + " WHERE "
            + ACTIVE_LEASE
            + " AND "
            + PROPERTY_FILTER
            + " AND lu.valid_from <= :date AND (lu.valid_to IS NULL OR lu.valid_to >= :date)";
    return jdbc.query(
        sql,
        params(propertyId).addValue("date", date),
        (rs, i) ->
            new OccupancyRow(
                rs.getLong("lease_id"),
                rs.getString("lease_type"),
                rs.getLong("rental_unit_id"),
                rs.getBigDecimal("share")));
  }

  /** Distinct persons who are parties of active leases (with a unit in scope) on the date. */
  public int personCount(Long propertyId, LocalDate date) {
    String sql =
        "SELECT count(DISTINCT lp.person_id) FROM lease_party lp"
            + " JOIN lease l ON l.id = lp.lease_id"
            + " WHERE "
            + ACTIVE_LEASE
            + " AND lp.valid_from <= :date AND (lp.valid_to IS NULL OR lp.valid_to >= :date)"
            + " AND EXISTS (SELECT 1 FROM lease_unit lu JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + "   WHERE lu.lease_id = l.id AND "
            + PROPERTY_FILTER
            + "   AND lu.valid_from <= :date AND (lu.valid_to IS NULL OR lu.valid_to >= :date))";
    Integer count =
        jdbc.queryForObject(sql, params(propertyId).addValue("date", date), Integer.class);
    return count == null ? 0 : count;
  }

  /**
   * Rent components of all non-draft leases that have a unit in scope during the year, with the
   * lease term and the condition period, for monthly figures and the yearly due.
   */
  public List<ComponentRow> rentComponents(Long propertyId, Year year) {
    String sql =
        "SELECT l.id AS lease_id, l.lease_type, l.start_date, l.end_date,"
            + " cp.valid_from, cp.valid_to, rc.component_type, rc.monthly_amount"
            + " FROM lease l"
            + " JOIN condition_period cp ON cp.lease_id = l.id"
            + " JOIN rent_component rc ON rc.condition_period_id = cp.id"
            + " WHERE l.draft = FALSE"
            + " AND cp.valid_from <= :yearEnd AND (cp.valid_to IS NULL OR cp.valid_to >= :yearStart)"
            + " AND l.start_date <= :yearEnd AND (l.end_date IS NULL OR l.end_date >= :yearStart)"
            + " AND EXISTS (SELECT 1 FROM lease_unit lu JOIN rental_unit ru ON ru.id = lu.rental_unit_id"
            + "   WHERE lu.lease_id = l.id AND "
            + PROPERTY_FILTER
            + "   AND lu.valid_from <= :yearEnd AND (lu.valid_to IS NULL OR lu.valid_to >= :yearStart))";
    MapSqlParameterSource params =
        params(propertyId)
            .addValue("yearStart", year.atDay(1))
            .addValue("yearEnd", year.atMonth(12).atEndOfMonth());
    return jdbc.query(
        sql,
        params,
        (rs, i) ->
            new ComponentRow(
                rs.getLong("lease_id"),
                rs.getString("lease_type"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getObject("valid_from", LocalDate.class),
                rs.getObject("valid_to", LocalDate.class),
                rs.getString("component_type"),
                rs.getBigDecimal("monthly_amount")));
  }

  private static MapSqlParameterSource params(Long propertyId) {
    return new MapSqlParameterSource().addValue("propertyId", propertyId, Types.BIGINT);
  }

  /** A unit in stock on the reference date. */
  public record UnitRow(long unitId, UnitType unitType, BigDecimal livingArea) {}

  /** One lease unit valid on the reference date. */
  public record OccupancyRow(long leaseId, String leaseType, long unitId, BigDecimal share) {}

  /** One rent component of a condition period, with the lease term. */
  public record ComponentRow(
      long leaseId,
      String leaseType,
      LocalDate leaseStart,
      LocalDate leaseEnd,
      LocalDate validFrom,
      LocalDate validTo,
      String componentType,
      BigDecimal monthlyAmount) {}
}

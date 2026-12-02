package de.immomaster.reporting.internal.query;

import de.immomaster.common.Money;
import java.sql.Types;
import java.time.Month;
import java.time.Year;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only queries on the costs tables for the cashflow report (F-62). Allowed for reporting only
 * (overview §3); nothing here writes.
 */
@Repository
@Transactional(readOnly = true)
public class CashflowQueries {

  private final NamedParameterJdbcTemplate jdbc;

  public CashflowQueries(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Sum of the invoices of the property (or all active properties) per month of the invoice date.
   * Credit notes are negative and reduce the sum.
   *
   * @return only months with invoices; the sums are exact, as stored
   */
  public Map<Month, Money> expensesByMonth(Long propertyId, Year year) {
    String sql =
        "SELECT CAST(EXTRACT(MONTH FROM i.invoice_date) AS INTEGER) AS month,"
            + " SUM(i.amount) AS amount"
            + " FROM invoice i JOIN cost_item ci ON ci.id = i.cost_item_id"
            + " WHERE i.invoice_date BETWEEN :yearStart AND :yearEnd AND "
            + PropertyScope.filterOn("ci.property_id")
            + " GROUP BY 1";
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("propertyId", propertyId, Types.BIGINT)
            .addValue("yearStart", year.atDay(1))
            .addValue("yearEnd", year.atMonth(12).atEndOfMonth());
    Map<Month, Money> result = new EnumMap<>(Month.class);
    jdbc.query(
        sql,
        params,
        rs -> {
          result.put(Month.of(rs.getInt("month")), Money.of(rs.getBigDecimal("amount")));
        });
    return result;
  }
}

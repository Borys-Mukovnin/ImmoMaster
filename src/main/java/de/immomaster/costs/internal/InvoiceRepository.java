package de.immomaster.costs.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Invoices (F-32). */
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

  /** Whether a cost item has at least one invoice; such items are ended, not deleted (F-31). */
  boolean existsByCostItemId(long costItemId);

  /** The invoices of a cost item by invoice date, then ID. */
  List<Invoice> findByCostItemIdOrderByInvoiceDateAscIdAsc(long costItemId);

  /** Sum of the invoice amounts of a cost item, 0 if it has none (F-32). */
  @Query(
      nativeQuery = true,
      value = "SELECT COALESCE(SUM(amount), 0) FROM invoice WHERE cost_item_id = :costItemId")
  BigDecimal sumByCostItemId(@Param("costItemId") long costItemId);

  /** The invoices of all cost items of a property and settlement year. */
  @Query(
      "select i from Invoice i join fetch i.costItem c"
          + " where c.propertyId = :propertyId and c.year = :year order by i.invoiceDate")
  List<Invoice> findByPropertyAndYear(
      @Param("propertyId") long propertyId, @Param("year") int year);

  /**
   * Invoice count and sum per cost item of a property and settlement year in one query (F-32: item
   * amount = sum of invoices). Items without invoices are included with 0 and 0 €.
   */
  @Query(
      nativeQuery = true,
      value =
          "SELECT c.id AS costItemId, COUNT(i.id) AS invoiceCount,"
              + " COALESCE(SUM(i.amount), 0) AS total"
              + " FROM cost_item c LEFT JOIN invoice i ON i.cost_item_id = c.id"
              + " WHERE c.property_id = :propertyId AND c.year = :year"
              + " GROUP BY c.id ORDER BY c.id")
  List<InvoiceTotal> totalsPerCostItem(
      @Param("propertyId") long propertyId, @Param("year") int year);

  /**
   * Sum of the invoice amounts of a property per month of the invoice date, for the cashflow report
   * (F-62). Months without invoices are not returned.
   */
  @Query(
      nativeQuery = true,
      value =
          "SELECT CAST(EXTRACT(YEAR FROM i.invoice_date) AS INTEGER) AS year,"
              + " CAST(EXTRACT(MONTH FROM i.invoice_date) AS INTEGER) AS month,"
              + " SUM(i.amount) AS total"
              + " FROM invoice i JOIN cost_item c ON c.id = i.cost_item_id"
              + " WHERE c.property_id = :propertyId AND i.invoice_date BETWEEN :from AND :to"
              + " GROUP BY 1, 2 ORDER BY 1, 2")
  List<MonthlyTotal> totalsPerMonth(
      @Param("propertyId") long propertyId,
      @Param("from") LocalDate from,
      @Param("to") LocalDate to);

  /** Invoice count and sum of one cost item. */
  interface InvoiceTotal {

    /** The cost item ID. */
    Long getCostItemId();

    /** Number of invoices, 0 if none. */
    Long getInvoiceCount();

    /** Sum of the invoice amounts, 0 if none. */
    BigDecimal getTotal();
  }

  /** Sum of the invoice amounts of one calendar month. */
  interface MonthlyTotal {

    /** The year. */
    Integer getYear();

    /** The month, 1–12. */
    Integer getMonth();

    /** Sum of the invoice amounts. */
    BigDecimal getTotal();
  }
}

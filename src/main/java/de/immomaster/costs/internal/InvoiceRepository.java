package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Invoices (F-32). */
public interface InvoiceRepository extends JpaRepository<Invoice, Long> {

  /** The invoices of a cost item by invoice date. */
  List<Invoice> findByCostItemIdOrderByInvoiceDateAsc(long costItemId);

  /** The invoices of all cost items of a property and settlement year. */
  @Query(
      "select i from Invoice i join fetch i.costItem c"
          + " where c.propertyId = :propertyId and c.year = :year order by i.invoiceDate")
  List<Invoice> findByPropertyAndYear(
      @Param("propertyId") long propertyId, @Param("year") int year);

  /** Invoices of a property dated within the period, for the cashflow report (F-62). */
  @Query(
      "select i from Invoice i join i.costItem c where c.propertyId = :propertyId"
          + " and i.invoiceDate between :from and :to order by i.invoiceDate")
  List<Invoice> findByPropertyAndInvoiceDateBetween(
      @Param("propertyId") long propertyId,
      @Param("from") LocalDate from,
      @Param("to") LocalDate to);

  /**
   * Sum of the invoice amounts of a cost item (F-32).
   *
   * @return the sum, 0 € if the item has no invoices
   */
  default Money sumAmount(long costItemId) {
    return Money.sum(
        findByCostItemIdOrderByInvoiceDateAsc(costItemId).stream()
            .map(Invoice::getAmount)
            .toList());
  }
}

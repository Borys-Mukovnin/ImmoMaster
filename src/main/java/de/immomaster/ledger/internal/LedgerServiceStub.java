package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.ledger.SettlementBooking;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Placeholder so that settlement and reporting can code and test against {@link LedgerService}
 * (interface-first, coordination.md §6) while the ledger is implemented. Each method names the
 * issue that replaces it; delete this class once all of them are done.
 */
@Service
class LedgerServiceStub implements LedgerService {

  @Override
  public List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period) {
    throw notYet("#17");
  }

  @Override
  public void bookSettlementResult(SettlementBooking booking) {
    throw notYet("#17");
  }

  @Override
  public List<LeaseBalance> balancesFor(long propertyId, LocalDate referenceDate) {
    throw notYet("#15");
  }

  @Override
  public Arrears arrearsFor(long leaseId, LocalDate referenceDate) {
    throw notYet("#15");
  }

  @Override
  public List<Arrears> arrearsOfProperty(long propertyId, LocalDate referenceDate) {
    throw notYet("#15");
  }

  @Override
  public List<MonthlyIncome> incomeByMonth(long propertyId, Year year) {
    throw notYet("#15");
  }

  @Override
  public List<Money> unassignedPaymentsByMonth(Year year) {
    throw notYet("#15");
  }

  private static UnsupportedOperationException notYet(String issue) {
    return new UnsupportedOperationException("Ledger not implemented yet: TODO " + issue);
  }
}

package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.masterdata.RentalUnitSummary;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Everything the account statement of a lease shows (F-23, figure 8), read in one transaction.
 *
 * @param lease the lease
 * @param propertyName name of the lease's property; {@code null} if it has none
 * @param units rental units the lease holds on the reference date (see {@code
 *     LeaseService.rentalUnitIdsOf}), ordered by rental unit ID
 * @param deposit the agreed deposit; {@code null} if none is recorded
 * @param partyNames display names of the lease's parties on the reference date (the last ones if
 *     the lease ended before)
 * @param components rent components valid on the reference date (the last day if the lease ended
 *     before)
 * @param referenceDate the reference date (Stichtag)
 * @param balance due, paid and arrears at the reference date (R-14, decision rule 4)
 * @param lines due and paid per month, charge type and due date at the reference date, paid ones
 *     included
 * @param charges all charges of the lease, for the journal
 * @param payments all payments of the lease, for the journal
 * @param allocations the current allocation rows per payment ID
 * @param chargesById all charges of the lease by ID, to describe allocations
 * @param allocationOrder the order payments without designation are allocated in (E-03)
 * @param payerIban IBAN of the latest payment that has one, unmasked; {@code null} if none
 */
public record AccountStatementData(
    LeaseSummary lease,
    String propertyName,
    List<RentalUnitSummary> units,
    Money deposit,
    List<String> partyNames,
    List<MonthlyRentComponent> components,
    LocalDate referenceDate,
    LeaseBalance balance,
    List<ArrearsItem> lines,
    List<Charge> charges,
    List<Payment> payments,
    Map<Long, List<PaymentAllocation>> allocations,
    Map<Long, Charge> chargesById,
    List<ChargeType> allocationOrder,
    String payerIban) {}

package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the balances of all leases of a property for the ledger pages (F-23, R-14). */
@Service
@Transactional(readOnly = true)
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
public class PropertyBalances {

  /** Earlier than any lease: ended and future leases can have an account, too. */
  private static final LocalDate BEGINNING = LocalDate.of(1900, 1, 1);

  private final LedgerService ledger;
  private final LeaseService leases;
  private final PropertyService properties;
  private final RentalUnitService units;
  private final PersonService persons;

  PropertyBalances(
      LedgerService ledger,
      LeaseService leases,
      PropertyService properties,
      RentalUnitService units,
      PersonService persons) {
    this.ledger = ledger;
    this.leases = leases;
    this.properties = properties;
    this.units = units;
    this.persons = persons;
  }

  /**
   * The properties to choose from, deactivated ones included: their accounts may still be open.
   *
   * @return ordered by name
   */
  public List<PropertySummary> properties() {
    return properties.findAll();
  }

  /**
   * Finds a property, active or not.
   *
   * @return the property, empty if it doesn't exist
   */
  public Optional<PropertySummary> property(long propertyId) {
    return properties.findById(propertyId);
  }

  /**
   * Balance of every lease of a property at a reference date, see {@link
   * LedgerService#balancesFor}.
   *
   * @param referenceDate the reference date (Stichtag)
   * @return one row per lease with charges or payments up to the date, ordered by lease ID
   */
  public List<PropertyBalanceRow> balances(long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    List<LeaseBalance> balances = ledger.balancesFor(propertyId, referenceDate);
    Map<Long, LeaseDetails> details =
        leases.leaseDetailsOfProperty(propertyId, DateRange.from(BEGINNING)).stream()
            .collect(Collectors.toMap(d -> d.lease().id(), Function.identity()));
    Map<Long, String> codes = new HashMap<>();
    for (RentalUnitSummary unit : units.findByProperty(propertyId)) {
      codes.put(unit.id(), unit.code());
    }
    Map<Long, List<Long>> personIds = new HashMap<>();
    details.forEach((id, d) ->
        personIds.put(
            id, LeaseDay.personIds(d.parties(), LeaseDay.within(d.lease(), referenceDate))));
    Map<Long, String> names =
        persons
            .findByIds(personIds.values().stream().flatMap(List::stream).distinct().toList())
            .stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));

    List<PropertyBalanceRow> rows = new ArrayList<>();
    for (LeaseBalance balance : balances) {
      LeaseDetails lease = details.get(balance.leaseId());
      if (lease == null) {
        continue; // changed between the two reads
      }
      LocalDate day = LeaseDay.within(lease.lease(), referenceDate);
      rows.add(
          new PropertyBalanceRow(
              lease.lease(),
              personIds.get(balance.leaseId()).stream()
                  .map(names::get)
                  .filter(Objects::nonNull)
                  .toList(),
              LeaseDay.validOrLast(lease.leaseUnits(), LeaseUnitSummary::active, day).stream()
                  .map(u -> codes.get(u.rentalUnitId()))
                  .filter(Objects::nonNull)
                  .distinct()
                  .sorted()
                  .toList(),
              balance));
    }
    return rows;
  }
}

package de.immomaster.lease.internal;

import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.OccupancyOverviewService;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Occupancy overview (F-03). See {@link OccupancyOverviewService} for the rules. */
@Service
@Transactional(readOnly = true)
class OccupancyOverviewServiceImpl implements OccupancyOverviewService {

  private final RentalUnitService rentalUnits;
  private final LeaseService leases;
  private final PersonService persons;
  private final LeaseRepository leaseRepository;

  OccupancyOverviewServiceImpl(
      RentalUnitService rentalUnits,
      LeaseService leases,
      PersonService persons,
      LeaseRepository leaseRepository) {
    this.rentalUnits = rentalUnits;
    this.leases = leases;
    this.persons = persons;
    this.leaseRepository = leaseRepository;
  }

  @Override
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  public List<UnitOccupancy> overview(long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    List<RentalUnitSummary> units = rentalUnits.findByProperty(propertyId);
    if (units.isEmpty()) {
      return List.of();
    }
    List<LeaseDetails> details =
        leases.leaseDetailsOfProperty(propertyId, OccupancyOverviewBuilder.ALL_TIME);
    Set<Long> personIds =
        details.stream()
            .flatMap(d -> d.parties().stream())
            .map(LeasePartySummary::personId)
            .collect(Collectors.toSet());
    Map<Long, String> names = new HashMap<>();
    for (PersonSummary person : persons.findByIds(personIds)) {
      names.put(person.id(), person.displayName());
    }
    // the termination date is not part of the public LeaseSummary; read it inside the module
    Map<Long, LocalDate> terminations = new HashMap<>();
    for (Lease lease :
        leaseRepository.findAllById(details.stream().map(d -> d.lease().id()).toList())) {
      if (lease.getTerminationReceivedOn() != null) {
        terminations.put(lease.getId(), lease.getTerminationReceivedOn());
      }
    }
    return OccupancyOverviewBuilder.build(units, details, names, terminations, referenceDate);
  }
}

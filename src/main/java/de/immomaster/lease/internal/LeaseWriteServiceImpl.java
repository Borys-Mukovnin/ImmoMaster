package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.ConditionData;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitData;
import de.immomaster.lease.LeaseWriteService;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.RentComponentType;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link LeaseWriteService} on the lease aggregate. See the interface for the rules.
 *
 * <p>{@link SettlementLock} comes from the settlement module; until its bean exists, nothing is
 * locked (same as costs and ledger).
 */
@Service
class LeaseWriteServiceImpl implements LeaseWriteService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  static final int DEFAULT_NOTICE_PERIOD_MONTHS = 3;
  private static final int MAX_NOTICE_PERIOD_MONTHS = 120;
  static final String NEW_LEASE = "NEW_LEASE";

  private final LeaseRepository leases;
  private final LeaseNumbers leaseNumbers;
  private final LeaseService leaseQueries;
  private final OccupancyService occupancy;
  private final RentalUnitService rentalUnits;
  private final PersonService persons;
  private final ObjectProvider<SettlementLock> settlementLock;
  private final ApplicationEventPublisher events;
  private final EntityManager em;

  LeaseWriteServiceImpl(
      LeaseRepository leases,
      LeaseNumbers leaseNumbers,
      LeaseService leaseQueries,
      OccupancyService occupancy,
      RentalUnitService rentalUnits,
      PersonService persons,
      ObjectProvider<SettlementLock> settlementLock,
      ApplicationEventPublisher events,
      EntityManager em) {
    this.leases = leases;
    this.leaseNumbers = leaseNumbers;
    this.leaseQueries = leaseQueries;
    this.occupancy = occupancy;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.settlementLock = settlementLock;
    this.events = events;
    this.em = em;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult create(LeaseData data) {
    Checked checked = check(data, null, true);
    Lease lease =
        new Lease(
            leaseNumbers.next(checked.data().startDate()),
            checked.data().leaseType(),
            checked.data().startDate(),
            checked.data().endDate(),
            checked.noticePeriodMonths());
    lease.finishDraft();
    addParts(lease, checked.data());
    publish(lease, checked.propertyId());
    return result(lease, checked);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult saveDraft(Long leaseId, Long expectedVersion, LeaseData data) {
    if (leaseId == null) {
      Checked checked = check(data, null, false);
      Lease lease =
          new Lease(
              leaseNumbers.next(checked.data().startDate()),
              checked.data().leaseType(),
              checked.data().startDate(),
              checked.data().endDate(),
              checked.noticePeriodMonths());
      addParts(lease, checked.data());
      return result(lease, checked);
    }
    Lease lease = loadDraft(leaseId, expectedVersion);
    Checked checked = check(data, leaseId, false);
    lease.replaceDraftHead(
        checked.data().leaseType(),
        checked.data().startDate(),
        checked.data().endDate(),
        checked.noticePeriodMonths());
    // Delete in FK order with a flush in between: rent components (with the condition periods)
    // reference the lease units, and that FK is not deferred.
    lease.clearDraftConditionPeriods();
    em.flush();
    lease.clearDraftUnitsAndParties();
    em.flush();
    addParts(lease, checked.data());
    return result(lease, checked);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult activate(long leaseId, long expectedVersion) {
    Lease lease = loadDraft(leaseId, expectedVersion);
    Checked checked = check(StoredLease.toData(lease), leaseId, true);
    lease.finishDraft();
    em.flush();
    publish(lease, checked.propertyId());
    return result(lease, checked);
  }

  private Lease loadDraft(long leaseId, Long expectedVersion) {
    Lease lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new BusinessException("Der Mietvertrag existiert nicht."));
    if (expectedVersion == null || lease.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Lease.class, leaseId);
    }
    // F-85: the lease version locks the whole aggregate. Raise it now (not at commit like
    // OPTIMISTIC_FORCE_INCREMENT), so the version returned to the form is the committed one. The
    // UPDATE checks the version, so a concurrent change is rejected here.
    em.lock(lease, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    if (!lease.isDraft()) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist kein Entwurf mehr und kann hier nicht"
              + " geändert werden.");
    }
    return lease;
  }

  /** The checked input with derived values. */
  private record Checked(
      LeaseData data, int noticePeriodMonths, Long propertyId, List<String> warnings) {}

  /**
   * Checks the input. Drafts get the checks needed to store them consistently; {@code complete}
   * adds the checks of an active lease (see {@link LeaseWriteService}).
   */
  private Checked check(LeaseData data, Long leaseId, boolean complete) {
    if (data == null || data.leaseType() == null) {
      throw new BusinessException("Bitte die Vertragsart wählen.");
    }
    if (data.startDate() == null) {
      throw new BusinessException("Bitte den Mietbeginn angeben.");
    }
    if (data.endDate() != null && data.endDate().isBefore(data.startDate())) {
      throw new BusinessException("Das Mietende darf nicht vor dem Mietbeginn liegen.");
    }
    int notice =
        data.noticePeriodMonths() == null
            ? DEFAULT_NOTICE_PERIOD_MONTHS
            : data.noticePeriodMonths();
    if (notice < 0 || notice > MAX_NOTICE_PERIOD_MONTHS) {
      throw new BusinessException(
          "Die Kündigungsfrist muss zwischen 0 und "
              + MAX_NOTICE_PERIOD_MONTHS
              + " Monaten"
              + " liegen.");
    }
    checkParties(data.parties());
    Set<Long> propertyIds = checkLeaseUnits(data.leaseUnits());

    if (complete) {
      if (data.parties().isEmpty()) {
        throw new BusinessException("Ein Mietvertrag braucht mindestens eine Vertragspartei.");
      }
      if (data.leaseUnits().isEmpty()) {
        throw new BusinessException("Ein Mietvertrag braucht mindestens eine Mieteinheit.");
      }
      if (propertyIds.size() > 1) {
        throw new BusinessException(
            "Alle Mieteinheiten eines Vertrags müssen zur selben Liegenschaft gehören.");
      }
    }
    List<String> warnings = checkConditions(data, complete);
    Long propertyId = propertyIds.size() == 1 ? propertyIds.iterator().next() : null;
    DateRange term = new DateRange(data.startDate(), data.endDate());
    if (complete && propertyId != null) {
      settlementLock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, term);
    }
    occupancy.checkOccupancy(
        leaseId,
        data.leaseUnits().stream()
            .map(u -> new PlannedOccupancy(u.rentalUnitId(), share(u), term))
            .toList());
    return new Checked(data, notice, propertyId, warnings);
  }

  private void checkParties(List<LeasePartyData> parties) {
    Set<Long> seen = new HashSet<>();
    for (LeasePartyData party : parties) {
      if (party == null || party.personId() == null || party.role() == null) {
        throw new BusinessException("Bitte für jede Vertragspartei Person und Rolle wählen.");
      }
      if (!seen.add(party.personId())) {
        throw new BusinessException("Eine Person ist mehrfach als Vertragspartei angegeben.");
      }
    }
    if (!seen.isEmpty()
        && persons.findByIds(seen).stream()
                .map(PersonSummary::id)
                .collect(Collectors.toSet())
                .size()
            != seen.size()) {
      throw new BusinessException("Eine gewählte Person existiert nicht.");
    }
  }

  /** Checks the lease units and returns the properties of their rental units. */
  private Set<Long> checkLeaseUnits(List<LeaseUnitData> units) {
    Set<Long> seen = new HashSet<>();
    for (LeaseUnitData unit : units) {
      if (unit == null || unit.rentalUnitId() == null) {
        throw new BusinessException("Bitte für jede Vertragsposition eine Mieteinheit wählen.");
      }
      if (!seen.add(unit.rentalUnitId())) {
        throw new BusinessException("Eine Mieteinheit ist mehrfach im Vertrag angegeben.");
      }
      BigDecimal share = share(unit);
      if (share.signum() <= 0
          || share.compareTo(BigDecimal.ONE) > 0
          || share.stripTrailingZeros().scale() > 4) {
        throw new BusinessException(
            "Der Anteil einer Mieteinheit muss größer als 0 und höchstens 1 sein (bis zu vier"
                + " Nachkommastellen).");
      }
      checkAmount(unit.additionalRent(), "Die Zusatzmiete");
    }
    if (seen.isEmpty()) {
      return Set.of();
    }
    List<RentalUnitSummary> found = rentalUnits.findByIds(seen);
    if (found.size() != seen.size()) {
      throw new BusinessException("Eine gewählte Mieteinheit existiert nicht.");
    }
    return found.stream().map(RentalUnitSummary::propertyId).collect(Collectors.toSet());
  }

  private List<String> checkConditions(LeaseData data, boolean complete) {
    ConditionData conditions = data.conditions();
    if (conditions == null) {
      if (complete) {
        throw new BusinessException("Bitte die Konditionen (Kaltmiete, Personen) erfassen.");
      }
      // Additional rent is a component of the condition period, so it can't be kept without one.
      if (data.leaseUnits().stream().anyMatch(u -> u != null && u.additionalRent() != null)) {
        throw new BusinessException(
            "Die Zusatzmiete kann erst zusammen mit den Konditionen (Kaltmiete, Personen)"
                + " gespeichert werden.");
      }
      return List.of();
    }
    // The first condition period is stored as a whole, so once conditions are entered, base rent
    // and household size are needed even for a draft.
    if (conditions.baseRent() == null) {
      throw new BusinessException("Bitte die Kaltmiete angeben.");
    }
    checkAmount(conditions.baseRent(), "Die Kaltmiete");
    for (Map.Entry<RentComponentType, Money> prepayment : conditions.prepayments().entrySet()) {
      if (!prepayment.getKey().name().startsWith("PREPAYMENT_")) {
        throw new BusinessException("Als Vorauszahlung sind nur Vorauszahlungsarten erlaubt.");
      }
      checkAmount(prepayment.getValue(), "Eine Vorauszahlung");
    }
    if (conditions.householdSize() == null) {
      throw new BusinessException("Bitte die Anzahl der Personen im Haushalt angeben.");
    }
    if (conditions.householdSize() < 0) {
      throw new BusinessException("Die Anzahl der Personen im Haushalt darf nicht negativ sein.");
    }
    if (conditions.householdSize() == 0 && data.leaseType() == LeaseType.RESIDENTIAL) {
      return List.of(
          "Hinweis: Für den Wohnraummietvertrag sind 0 Personen im Haushalt erfasst. Bitte"
              + " prüfen, ob das korrekt ist.");
    }
    return List.of();
  }

  /**
   * BR-09: amounts are ≥ 0 and in whole cents (the columns are NUMERIC(14,2)). Also used by {@link
   * ConditionChangeServiceImpl}.
   */
  static void checkAmount(Money amount, String what) {
    if (amount == null) {
      return;
    }
    if (amount.isNegative()) {
      throw new BusinessException(what + " darf nicht negativ sein.");
    }
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException(what + " darf höchstens zwei Nachkommastellen haben.");
    }
  }

  private static BigDecimal share(LeaseUnitData unit) {
    return unit.share() == null ? BigDecimal.ONE : unit.share();
  }

  /**
   * Adds parties, lease units and the first condition period (BR-04: it starts with the lease) and
   * flushes. Parties and units hold for the whole term. The units are written before the condition
   * period, so the additional rent rows get their lease unit ID on insert (the unique key of
   * rent_component is not deferred).
   */
  private void addParts(Lease lease, LeaseData data) {
    LocalDate start = data.startDate();
    LocalDate end = data.endDate();
    for (LeasePartyData party : data.parties()) {
      lease.addParty(new LeaseParty(party.personId(), party.role(), start, end));
    }
    List<LeaseUnit> units = new ArrayList<>();
    for (LeaseUnitData unit : data.leaseUnits()) {
      units.add(lease.addLeaseUnit(new LeaseUnit(unit.rentalUnitId(), share(unit), start, end)));
    }
    // persist + flush, never save(): for a lease with an ID, save() merges and the new parts
    // would become copies, so the rent components below would point at unsaved units.
    if (lease.getId() == null) {
      em.persist(lease);
    }
    em.flush();
    ConditionData conditions = data.conditions();
    if (conditions == null) {
      return;
    }
    ConditionPeriod period =
        lease.addConditionPeriod(
            new ConditionPeriod(start, null, conditions.householdSize(), NEW_LEASE));
    period.addRentComponent(
        new RentComponent(RentComponentType.BASE_RENT, conditions.baseRent(), null));
    for (int i = 0; i < units.size(); i++) {
      Money additionalRent = data.leaseUnits().get(i).additionalRent();
      if (additionalRent != null) {
        period.addRentComponent(
            new RentComponent(RentComponentType.ADDITIONAL_RENT, additionalRent, units.get(i)));
      }
    }
    conditions
        .prepayments()
        .forEach((type, amount) -> period.addRentComponent(new RentComponent(type, amount, null)));
    em.flush();
  }

  private void publish(Lease lease, Long propertyId) {
    events.publishEvent(new LeaseChangedEvent(lease.getId(), propertyId, lease.getStartDate()));
  }

  private LeaseSaveResult result(Lease lease, Checked checked) {
    return new LeaseSaveResult(
        leaseQueries.findById(lease.getId()).orElseThrow(),
        lease.getVersion(),
        new ArrayList<>(checked.warnings()));
  }
}

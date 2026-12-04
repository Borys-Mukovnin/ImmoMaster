package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.ConditionData;
import de.immomaster.lease.ConditionPeriodData;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeaseDraft;
import de.immomaster.lease.LeaseImportData;
import de.immomaster.lease.LeaseImportException;
import de.immomaster.lease.LeaseImportField;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * {@link LeaseWriteService} on the lease aggregate. See the interface for the rules.
 *
 * <p>{@link SettlementLock} comes from the settlement module; until its bean exists, nothing is
 * locked (same as costs and ledger).
 */
@Service
class LeaseWriteServiceImpl implements LeaseWriteService {

  private static final int MAX_REMARK_LENGTH = 1000;
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  static final int DEFAULT_NOTICE_PERIOD_MONTHS = 3;
  private static final int MAX_NOTICE_PERIOD_MONTHS = 120;
  static final String NEW_LEASE = "NEW_LEASE";
  static final String IMPORT = "IMPORT";
  private static final int MAX_LEASE_NUMBER_LENGTH = 30;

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
    lease.changeRemark(checked.data().remark());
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
      lease.changeRemark(checked.data().remark());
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
    lease.changeRemark(checked.data().remark());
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

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult importLease(LeaseImportData data) {
    if (data == null) {
      throw new LeaseImportException(
          null,
          LeaseImportField.LEASE_NUMBER,
          null,
          "Es wurden keine Vertragsdaten übergeben.",
          null);
    }
    String number = data.leaseNumber() == null ? "" : data.leaseNumber().strip();
    ImportCheck at = new ImportCheck(number.isEmpty() ? null : number);
    at.field(LeaseImportField.LEASE_NUMBER, null, () -> checkImportedNumber(number));
    at.field(LeaseImportField.LEASE_TYPE, null, () -> checkLeaseType(data.leaseType()));
    at.field(LeaseImportField.START_DATE, null, () -> checkStartDate(data.startDate()));
    LeaseData head =
        new LeaseData(
            data.leaseType(),
            data.startDate(),
            data.endDate(),
            data.noticePeriodMonths(),
            data.parties(),
            data.leaseUnits(),
            null);
    at.field(LeaseImportField.END_DATE, null, () -> checkEndDate(head));
    int notice =
        at.field(
            LeaseImportField.NOTICE_PERIOD, null, () -> noticePeriod(data.noticePeriodMonths()));
    at.field(LeaseImportField.PARTIES, null, () -> checkParties(data.parties()));
    at.field(LeaseImportField.PARTIES, null, () -> checkHasParties(data.parties()));
    Set<Long> propertyIds =
        at.field(LeaseImportField.LEASE_UNITS, null, () -> checkLeaseUnits(data.leaseUnits()));
    at.field(
        LeaseImportField.LEASE_UNITS,
        null,
        () -> {
          checkHasUnitsOfOneProperty(data.leaseUnits(), propertyIds);
          if (data.leaseUnits().stream().anyMatch(u -> u.additionalRent() != null)) {
            throw new BusinessException(
                "Die Zusatzmiete wird beim Import je Konditionsperiode angegeben, nicht je"
                    + " Mieteinheit.");
          }
        });
    List<String> warnings = checkImportedConditions(at, data);
    Long propertyId = propertyIds.iterator().next();
    at.field(LeaseImportField.START_DATE, null, () -> checkNotLocked(propertyId, head));
    at.field(LeaseImportField.LEASE_UNITS, null, () -> checkOccupancy(null, head));

    Lease lease = new Lease(number, data.leaseType(), data.startDate(), data.endDate(), notice);
    lease.finishDraft();
    addParts(lease, head);
    addImportedConditionPeriods(lease, data);
    publish(lease, propertyId);
    return new LeaseSaveResult(
        leaseQueries.findById(lease.getId()).orElseThrow(), lease.getVersion(), warnings);
  }

  /** The given lease number: set, short enough for the column and not taken yet. */
  private void checkImportedNumber(String number) {
    if (number.isEmpty()) {
      throw new BusinessException("Bitte die Vertragsnummer angeben.");
    }
    if (number.length() > MAX_LEASE_NUMBER_LENGTH) {
      throw new BusinessException(
          "Die Vertragsnummer darf höchstens " + MAX_LEASE_NUMBER_LENGTH + " Zeichen haben.");
    }
    leaseNumbers.reserve(number);
    // case-insensitive like the search by lease number (F-21), so no two leases are ambiguous
    if (leaseQueries.findByLeaseNumber(number).isPresent()) {
      throw new BusinessException("Die Vertragsnummer " + number + " ist schon vergeben.");
    }
  }

  /**
   * Checks the condition periods: at least one, the first starting with the lease, no two on the
   * same day, none after the lease end (BR-04), and each like the conditions of a new lease
   * (BR-09).
   */
  private List<String> checkImportedConditions(ImportCheck at, LeaseImportData data) {
    List<ConditionPeriodData> periods = data.conditionPeriods();
    at.field(
        LeaseImportField.VALID_FROM,
        null,
        () -> {
          if (periods.isEmpty()) {
            throw new BusinessException("Bitte mindestens eine Konditionsperiode angeben.");
          }
          if (periods.stream().anyMatch(p -> p.validFrom() == null)) {
            throw new BusinessException("Bitte für jede Konditionsperiode „gültig ab“ angeben.");
          }
        });
    List<ConditionPeriodData> sorted = sortedPeriods(periods);
    Set<Long> unitIds =
        data.leaseUnits().stream().map(LeaseUnitData::rentalUnitId).collect(Collectors.toSet());
    List<String> warnings = new ArrayList<>();
    LocalDate previous = null;
    for (ConditionPeriodData period : sorted) {
      LocalDate from = period.validFrom();
      boolean first = previous == null;
      LocalDate before = previous;
      at.field(
          LeaseImportField.VALID_FROM,
          from,
          () -> {
            if (first && !from.equals(data.startDate())) {
              throw new BusinessException(
                  "Die erste Konditionsperiode muss mit dem Mietbeginn beginnen.");
            }
            if (from.equals(before)) {
              throw new BusinessException("Zwei Konditionsperioden beginnen am selben Tag.");
            }
            if (data.endDate() != null && from.isAfter(data.endDate())) {
              throw new BusinessException(
                  "Eine Konditionsperiode darf nicht nach dem Mietende beginnen.");
            }
          });
      at.field(LeaseImportField.BASE_RENT, from, () -> checkBaseRent(period.baseRent()));
      at.field(LeaseImportField.PREPAYMENTS, from, () -> checkPrepayments(period.prepayments()));
      at.field(
          LeaseImportField.ADDITIONAL_RENT,
          from,
          () -> {
            for (Map.Entry<Long, Money> rent : period.additionalRent().entrySet()) {
              if (!unitIds.contains(rent.getKey())) {
                throw new BusinessException(
                    "Die Zusatzmiete gehört zu einer Mieteinheit, die nicht im Vertrag ist.");
              }
              checkAmount(rent.getValue(), "Die Zusatzmiete");
            }
          });
      for (String warning :
          at.field(
              LeaseImportField.HOUSEHOLD_SIZE,
              from,
              () -> checkHouseholdSize(period.householdSize(), data.leaseType()))) {
        if (!warnings.contains(warning)) {
          warnings.add(warning);
        }
      }
      previous = from;
    }
    return warnings;
  }

  private static List<ConditionPeriodData> sortedPeriods(List<ConditionPeriodData> periods) {
    List<ConditionPeriodData> sorted = new ArrayList<>(periods);
    sorted.sort(Comparator.comparing(ConditionPeriodData::validFrom));
    return sorted;
  }

  /**
   * Stores the condition periods gaplessly (BR-04): each runs until the day before the next one,
   * the last one is open-ended, like a period added by a condition change (F-11).
   */
  private void addImportedConditionPeriods(Lease lease, LeaseImportData data) {
    Map<Long, LeaseUnit> unitsByRentalUnit = new HashMap<>();
    for (LeaseUnit unit : lease.getLeaseUnits()) {
      unitsByRentalUnit.put(unit.getRentalUnitId(), unit);
    }
    List<ConditionPeriodData> sorted = sortedPeriods(data.conditionPeriods());
    for (int i = 0; i < sorted.size(); i++) {
      ConditionPeriodData entry = sorted.get(i);
      LocalDate validTo = i + 1 < sorted.size() ? sorted.get(i + 1).validFrom().minusDays(1) : null;
      ConditionPeriod period =
          lease.addConditionPeriod(
              new ConditionPeriod(entry.validFrom(), validTo, entry.householdSize(), IMPORT));
      period.addRentComponent(
          new RentComponent(RentComponentType.BASE_RENT, entry.baseRent(), null));
      entry
          .additionalRent()
          .forEach((rentalUnitId, amount) ->
              period.addRentComponent(
                  new RentComponent(
                      RentComponentType.ADDITIONAL_RENT,
                      amount,
                      unitsByRentalUnit.get(rentalUnitId))));
      entry
          .prepayments()
          .forEach(
              (type, amount) -> period.addRentComponent(new RentComponent(type, amount, null)));
    }
    em.flush();
  }

  /** Runs the checks of an imported lease and names the field of the first rule it breaks. */
  private record ImportCheck(String leaseNumber) {

    void field(LeaseImportField field, LocalDate validFrom, Runnable check) {
      field(
          field,
          validFrom,
          () -> {
            check.run();
            return null;
          });
    }

    <T> T field(LeaseImportField field, LocalDate validFrom, Supplier<T> check) {
      try {
        return check.get();
      } catch (LeaseImportException e) {
        throw e;
      } catch (BusinessException e) {
        throw new LeaseImportException(leaseNumber, field, validFrom, e.getMessage(), e);
      }
    }
  }

  @Override
  @Transactional(readOnly = true)
  @PreAuthorize(WRITE_ROLES)
  public List<String> check(Long leaseId, LeaseData data, boolean complete) {
    return check(data, leaseId, complete).warnings();
  }

  @Override
  @Transactional(readOnly = true)
  @PreAuthorize(WRITE_ROLES)
  public Optional<LeaseDraft> findDraft(long leaseId) {
    return leases
        .findById(leaseId)
        .filter(Lease::isDraft)
        .map(lease ->
            new LeaseDraft(
                leaseQueries.findById(leaseId).orElseThrow(),
                lease.getVersion(),
                StoredLease.toData(lease)));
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
    checkLeaseType(data == null ? null : data.leaseType());
    checkStartDate(data.startDate());
    checkEndDate(data);
    int notice = noticePeriod(data.noticePeriodMonths());
    if (data.remark() != null && data.remark().length() > MAX_REMARK_LENGTH) {
      throw new BusinessException(
          "Die Bemerkung darf höchstens " + MAX_REMARK_LENGTH + " Zeichen lang sein.");
    }
    checkParties(data.parties());
    Set<Long> propertyIds = checkLeaseUnits(data.leaseUnits());

    if (complete) {
      checkHasParties(data.parties());
      checkHasUnitsOfOneProperty(data.leaseUnits(), propertyIds);
    }
    List<String> warnings = checkConditions(data, complete);
    Long propertyId = propertyIds.size() == 1 ? propertyIds.iterator().next() : null;
    if (complete) {
      checkNotLocked(propertyId, data);
    }
    checkOccupancy(leaseId, data);
    return new Checked(data, notice, propertyId, warnings);
  }

  private static void checkLeaseType(LeaseType leaseType) {
    if (leaseType == null) {
      throw new BusinessException("Bitte die Vertragsart wählen.");
    }
  }

  private static void checkStartDate(LocalDate startDate) {
    if (startDate == null) {
      throw new BusinessException("Bitte den Mietbeginn angeben.");
    }
  }

  private static void checkEndDate(LeaseData data) {
    if (data.endDate() != null && data.endDate().isBefore(data.startDate())) {
      throw new BusinessException("Das Mietende darf nicht vor dem Mietbeginn liegen.");
    }
  }

  private static int noticePeriod(Integer months) {
    int notice = months == null ? DEFAULT_NOTICE_PERIOD_MONTHS : months;
    if (notice < 0 || notice > MAX_NOTICE_PERIOD_MONTHS) {
      throw new BusinessException(
          "Die Kündigungsfrist muss zwischen 0 und "
              + MAX_NOTICE_PERIOD_MONTHS
              + " Monaten"
              + " liegen.");
    }
    return notice;
  }

  private static void checkHasParties(List<LeasePartyData> parties) {
    if (parties.isEmpty()) {
      throw new BusinessException("Ein Mietvertrag braucht mindestens eine Vertragspartei.");
    }
  }

  private static void checkHasUnitsOfOneProperty(List<LeaseUnitData> units, Set<Long> propertyIds) {
    if (units.isEmpty()) {
      throw new BusinessException("Ein Mietvertrag braucht mindestens eine Mieteinheit.");
    }
    if (propertyIds.size() > 1) {
      throw new BusinessException(
          "Alle Mieteinheiten eines Vertrags müssen zur selben Liegenschaft gehören.");
    }
  }

  private void checkNotLocked(Long propertyId, LeaseData data) {
    if (propertyId != null) {
      settlementLock
          .getIfAvailable(SettlementLock::none)
          .assertNotLocked(propertyId, new DateRange(data.startDate(), data.endDate()));
    }
  }

  private void checkOccupancy(Long leaseId, LeaseData data) {
    DateRange term = new DateRange(data.startDate(), data.endDate());
    occupancy.checkOccupancy(
        leaseId,
        data.leaseUnits().stream()
            .map(u -> new PlannedOccupancy(u.rentalUnitId(), share(u), term))
            .toList());
  }

  /**
   * Checks the parties: person and role set, no person twice, every person exists and is not
   * anonymized (F-82). When the lease is saved, the persons are locked (after the lease itself, the
   * same order as the deletion run). A deletion run anonymizing one of them at the same moment
   * either has already anonymized the person, which is seen here, or waits for this lease and then
   * finds the new lease and skips the person.
   */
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
    if (seen.isEmpty()) {
      return;
    }
    List<PersonSummary> found =
        TransactionSynchronizationManager.isCurrentTransactionReadOnly()
            ? persons.findByIds(seen) // only checking the form, nothing is saved
            : persons.lockForReference(seen);
    long usable = found.stream().filter(p -> !p.anonymized()).count();
    if (usable != seen.size()) {
      // an anonymized person has no name or address any more: for the user it no longer exists
      throw new BusinessException("Die gewählte Person existiert nicht.");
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
    checkBaseRent(conditions.baseRent());
    checkPrepayments(conditions.prepayments());
    return checkHouseholdSize(conditions.householdSize(), data.leaseType());
  }

  private static void checkBaseRent(Money baseRent) {
    if (baseRent == null) {
      throw new BusinessException("Bitte die Kaltmiete angeben.");
    }
    checkAmount(baseRent, "Die Kaltmiete");
  }

  private static void checkPrepayments(Map<RentComponentType, Money> prepayments) {
    for (Map.Entry<RentComponentType, Money> prepayment : prepayments.entrySet()) {
      if (!prepayment.getKey().name().startsWith("PREPAYMENT_")) {
        throw new BusinessException("Als Vorauszahlung sind nur Vorauszahlungsarten erlaubt.");
      }
      checkAmount(prepayment.getValue(), "Eine Vorauszahlung");
    }
  }

  /** BR-09: household size at least 0; returns the hint for 0 persons in a residential lease. */
  private static List<String> checkHouseholdSize(Integer householdSize, LeaseType leaseType) {
    if (householdSize == null) {
      throw new BusinessException("Bitte die Anzahl der Personen im Haushalt angeben.");
    }
    if (householdSize < 0) {
      throw new BusinessException("Die Anzahl der Personen im Haushalt darf nicht negativ sein.");
    }
    if (householdSize == 0 && leaseType == LeaseType.RESIDENTIAL) {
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

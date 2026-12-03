package de.immomaster.lease.internal;

import static de.immomaster.lease.internal.LeaseWriteServiceImpl.checkAmount;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.ConditionChangeData;
import de.immomaster.lease.ConditionChangeService;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.RentComponentType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ConditionChangeService} on the lease aggregate. See the interface for the rules.
 *
 * <p>{@link SettlementLock} comes from the settlement module; until its bean exists, nothing is
 * locked (same as {@link LeaseWriteServiceImpl}).
 */
@Service
class ConditionChangeServiceImpl implements ConditionChangeService {

  private static final Set<RentComponentType> PREPAYMENT_TYPES =
      EnumSet.of(
          RentComponentType.PREPAYMENT_OPERATING,
          RentComponentType.PREPAYMENT_HEATING,
          RentComponentType.PREPAYMENT_UTILITIES);

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final LeaseRepository leases;
  private final LeaseService leaseQueries;
  private final ObjectProvider<SettlementLock> settlementLock;
  private final ApplicationEventPublisher events;
  private final EntityManager em;

  ConditionChangeServiceImpl(
      LeaseRepository leases,
      LeaseService leaseQueries,
      ObjectProvider<SettlementLock> settlementLock,
      ApplicationEventPublisher events,
      EntityManager em) {
    this.leases = leases;
    this.leaseQueries = leaseQueries;
    this.settlementLock = settlementLock;
    this.events = events;
    this.em = em;
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public LeaseSaveResult changeConditions(
      long leaseId, long expectedVersion, ConditionChangeData data) {
    Lease lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new BusinessException("Der Mietvertrag existiert nicht."));
    if (lease.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Lease.class, leaseId);
    }
    // F-85: the lease version locks the whole aggregate (see Lease); raise it now, so the version
    // returned to the form is the committed one and a concurrent change is rejected here.
    em.lock(lease, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    if (lease.isDraft()) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist ein Entwurf. Seine Konditionen werden im Assistenten geändert.");
    }
    if (lease.getAnonymizedOn() != null) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist anonymisiert und kann nicht geändert werden.");
    }
    List<String> warnings = check(lease, data);

    ConditionPeriod current = periodOn(lease, data.validFrom());
    DateRange affected = new DateRange(data.validFrom(), current.getValidTo());
    checkAdditionalRentUnits(lease, data, affected);
    if (!changes(current, data)) {
      throw new BusinessException("Die Konditionen sind unverändert. Es wurde nichts gespeichert.");
    }
    LeaseSummary summary = leaseQueries.findById(leaseId).orElseThrow();
    if (summary.propertyId() != null) {
      settlementLock
          .getIfAvailable(SettlementLock::none)
          .assertNotLocked(summary.propertyId(), affected);
    }

    ConditionPeriod target;
    if (current.getValidFrom().equals(data.validFrom())) {
      // A change on the day a period starts corrects it; the first period stays the lease's start.
      current.clearRentComponents();
      em.flush();
      String reason =
          LeaseWriteServiceImpl.NEW_LEASE.equals(current.getChangeReason())
              ? LeaseWriteServiceImpl.NEW_LEASE
              : data.reason().name();
      current.correct(data.householdSize(), reason);
      target = current;
    } else {
      LocalDate formerEnd = current.getValidTo();
      current.endOn(data.validFrom().minusDays(1));
      target =
          lease.addConditionPeriod(
              new ConditionPeriod(
                  data.validFrom(), formerEnd, data.householdSize(), data.reason().name()));
    }
    addComponents(lease, target, data);
    em.flush();

    events.publishEvent(new LeaseChangedEvent(leaseId, summary.propertyId(), data.validFrom()));
    return new LeaseSaveResult(summary, lease.getVersion(), warnings);
  }

  /** Checks the input (BR-09 and the lease term) and returns the warnings. */
  private static List<String> check(Lease lease, ConditionChangeData data) {
    if (data == null || data.validFrom() == null) {
      throw new BusinessException("Bitte das Datum „gültig ab“ angeben.");
    }
    if (data.reason() == null) {
      throw new BusinessException("Bitte den Grund der Änderung wählen.");
    }
    DateRange term = new DateRange(lease.getStartDate(), lease.getEndDate());
    if (!term.contains(data.validFrom())) {
      throw new BusinessException(
          "Das Datum „gültig ab“ muss innerhalb der Vertragslaufzeit liegen ("
              + lease.getStartDate().format(GERMAN_DATE)
              + " bis "
              + (lease.getEndDate() == null
                  ? "unbefristet"
                  : lease.getEndDate().format(GERMAN_DATE))
              + ").");
    }
    if (data.baseRent() == null) {
      throw new BusinessException("Bitte die Kaltmiete angeben.");
    }
    checkAmount(data.baseRent(), "Die Kaltmiete");
    for (Map.Entry<RentComponentType, Money> prepayment : data.prepayments().entrySet()) {
      if (!PREPAYMENT_TYPES.contains(prepayment.getKey())) {
        throw new BusinessException("Als Vorauszahlung sind nur Vorauszahlungsarten erlaubt.");
      }
      checkAmount(prepayment.getValue(), "Eine Vorauszahlung");
    }
    for (Map.Entry<Long, Money> additional : data.additionalRents().entrySet()) {
      if (unitOf(lease, additional.getKey()) == null) {
        throw new BusinessException(
            "Die Zusatzmiete ist für eine Mieteinheit angegeben, die nicht zu diesem Vertrag"
                + " gehört.");
      }
      checkAmount(additional.getValue(), "Die Zusatzmiete");
    }
    if (data.householdSize() == null) {
      throw new BusinessException("Bitte die Anzahl der Personen im Haushalt angeben.");
    }
    if (data.householdSize() < 0) {
      throw new BusinessException("Die Anzahl der Personen im Haushalt darf nicht negativ sein.");
    }
    if (data.householdSize() == 0 && lease.getLeaseType() == LeaseType.RESIDENTIAL) {
      return List.of(
          "Hinweis: Für den Wohnraummietvertrag sind 0 Personen im Haushalt erfasst. Bitte"
              + " prüfen, ob das korrekt ist.");
    }
    return List.of();
  }

  /** Additional rent only for lease units the tenant rents during the new period. */
  private static void checkAdditionalRentUnits(
      Lease lease, ConditionChangeData data, DateRange newPeriod) {
    for (Long leaseUnitId : data.additionalRents().keySet()) {
      LeaseUnit unit = unitOf(lease, leaseUnitId);
      if (!newPeriod.overlaps(new DateRange(unit.getValidFrom(), unit.getValidTo()))) {
        throw new BusinessException(
            "Die Zusatzmiete ist für eine Mieteinheit angegeben, die in der neuen Periode nicht"
                + " mehr zum Vertrag gehört.");
      }
    }
  }

  private static ConditionPeriod periodOn(Lease lease, LocalDate day) {
    return lease.getConditionPeriods().stream()
        .filter(p -> new DateRange(p.getValidFrom(), p.getValidTo()).contains(day))
        .findFirst()
        .orElseThrow(() ->
            new BusinessException(
                "Für den "
                    + day.format(GERMAN_DATE)
                    + " sind keine Konditionen erfasst. Bitte die Vertragsdaten prüfen."));
  }

  private static LeaseUnit unitOf(Lease lease, Long leaseUnitId) {
    return lease.getLeaseUnits().stream()
        .filter(u -> Objects.equals(u.getId(), leaseUnitId))
        .findFirst()
        .orElse(null);
  }

  /** Whether the new values differ from the period's (amounts compared by value, not scale). */
  private static boolean changes(ConditionPeriod period, ConditionChangeData data) {
    if (period.getHouseholdSize() != data.householdSize()) {
      return true;
    }
    Map<String, Money> before = new HashMap<>();
    for (RentComponent component : period.getRentComponents()) {
      before.put(
          key(component.getComponentType(), component.getLeaseUnit()),
          component.getMonthlyAmount());
    }
    Map<String, Money> after = new HashMap<>();
    after.put(key(RentComponentType.BASE_RENT, null), data.baseRent());
    data.additionalRents()
        .forEach(
            (unit, amount) -> after.put(RentComponentType.ADDITIONAL_RENT + "#" + unit, amount));
    data.prepayments().forEach((type, amount) -> after.put(key(type, null), amount));
    if (!before.keySet().equals(after.keySet())) {
      return true;
    }
    return before.entrySet().stream()
        .anyMatch(e -> e.getValue().compareTo(after.get(e.getKey())) != 0);
  }

  private static String key(RentComponentType type, LeaseUnit unit) {
    return unit == null ? type.name() : type + "#" + unit.getId();
  }

  private static void addComponents(Lease lease, ConditionPeriod period, ConditionChangeData data) {
    List<RentComponent> components = new ArrayList<>();
    components.add(new RentComponent(RentComponentType.BASE_RENT, data.baseRent(), null));
    data.additionalRents()
        .forEach((unit, amount) ->
            components.add(
                new RentComponent(RentComponentType.ADDITIONAL_RENT, amount, unitOf(lease, unit))));
    data.prepayments()
        .forEach((type, amount) -> components.add(new RentComponent(type, amount, null)));
    components.forEach(period::addRentComponent);
  }
}

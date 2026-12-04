package de.immomaster.settlement.internal;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.security.Role;
import de.immomaster.document.PdfRenderer;
import de.immomaster.document.PdfStore;
import de.immomaster.lease.LeaseAnonymizationService;
import de.immomaster.settlement.SettlementLetter;
import de.immomaster.settlement.SettlementLetterService;
import de.immomaster.settlement.SettlementLetterStatus;
import de.immomaster.settlement.SettlementStatus;
import de.immomaster.settlement.internal.LetterComposer.PartyHeader;
import de.immomaster.settlement.internal.LetterComposer.PeriodData;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link SettlementLetterService}: renders the letters with {@code document.PdfRenderer}, keeps
 * them with {@code document.PdfStore} and records path and version on the party settlement (F-45,
 * F-46). A letter is created once per release number and never overwritten, so exactly the sent
 * letter can be opened again.
 */
@Service
@Transactional
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementLetterServiceImpl implements SettlementLetterService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String STORE_AREA = "settlement";
  private static final String TEMPLATE = "settlement/pdf/letter";

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final SettlementLineRepository lines;
  private final LeaseAnonymizationService leases;
  private final LetterComposer composer;
  private final PdfRenderer renderer;
  private final PdfStore store;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  SettlementLetterServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      SettlementLineRepository lines,
      LeaseAnonymizationService leases,
      LetterComposer composer,
      PdfRenderer renderer,
      PdfStore store,
      ApplicationEventPublisher events,
      ObjectProvider<Clock> clock) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.lines = lines;
    this.leases = leases;
    this.composer = composer;
    this.renderer = renderer;
    this.store = store;
    this.events = events;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  @Override
  @Transactional(readOnly = true)
  public List<SettlementLetterStatus> letters(long periodId) {
    SettlementPeriod period = periods.findById(periodId).orElse(null);
    if (period == null || !period.getStatus().isLocked()) {
      return List.of();
    }
    PeriodData data = composer.periodData(period);
    return partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
        .map(p -> {
          PartyHeader header;
          try {
            header = composer.header(data, p);
          } catch (BusinessException e) {
            // one broken party must not hide the others; creating its letter shows the reason
            header =
                new PartyHeader(
                    composer.leaseNumber(p.getLeaseId()), "Mietpartei nicht ermittelbar", "–");
          }
          return new SettlementLetterStatus(
              p.getLeaseId(),
              header.leaseNumber(),
              header.recipient(),
              header.units(),
              p.getBalance(),
              p.getPdfPath() == null ? null : p.getLetterVersion(),
              isCurrent(p),
              isArchived(p));
        })
        .toList();
  }

  @Override
  @PreAuthorize(WRITE_ROLES)
  public int createLetters(long periodId) {
    SettlementPeriod period = openForLetters(periodId);
    List<PartySettlement> missing =
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
            .filter(p -> !isCurrent(p))
            .toList();
    if (missing.isEmpty()) {
      return 0;
    }
    PeriodData data = composer.periodData(period);
    missing.forEach(p -> create(data, p));
    events.publishEvent(
        AuditEvent.of(
                "SETTLEMENT_LETTERS_CREATED",
                "Settlement",
                periodId,
                SettlementEntity.currentUser())
            .withDetails(
                Map.of(
                    "releaseNumber", Integer.toString(period.getReleaseNumber()),
                    "letters", Integer.toString(missing.size()))));
    return missing.size();
  }

  @Override
  @PreAuthorize(WRITE_ROLES)
  public boolean createLetter(long periodId, long leaseId) {
    SettlementPeriod period = openForLetters(periodId);
    PartySettlement party = party(periodId, leaseId);
    if (isCurrent(party)) {
      return false;
    }
    create(composer.periodData(period), party);
    events.publishEvent(
        AuditEvent.of(
                "SETTLEMENT_LETTERS_CREATED",
                "Settlement",
                periodId,
                SettlementEntity.currentUser())
            .withDetails(
                Map.of(
                    "releaseNumber", Integer.toString(period.getReleaseNumber()),
                    "leaseId", Long.toString(leaseId))));
    return true;
  }

  @Override
  public SettlementLetter download(long periodId, long leaseId, String actor) {
    SettlementPeriod period = released(periodId);
    PartySettlement party = party(periodId, leaseId);
    if (!isCurrent(party)) {
      throw new BusinessException("Für diese Mietpartei gibt es noch kein Schreiben.");
    }
    if (!mayOpen(party)) {
      throw archived();
    }
    SettlementLetter letter = load(period, party);
    audit(periodId, actor, Map.of("leaseId", Long.toString(leaseId)));
    return letter;
  }

  @Override
  public List<SettlementLetter> downloadAll(long periodId, String actor) {
    SettlementPeriod period = released(periodId);
    List<PartySettlement> current =
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
            .filter(SettlementLetterServiceImpl::isCurrent)
            .toList();
    if (current.isEmpty()) {
      throw new BusinessException("Für diese Periode gibt es noch keine Schreiben.");
    }
    List<SettlementLetter> letters =
        current.stream().filter(this::mayOpen).map(p -> load(period, p)).toList();
    if (letters.isEmpty()) {
      throw archived();
    }
    audit(periodId, actor, Map.of("letters", Integer.toString(letters.size())));
    return letters;
  }

  @Override
  @PreAuthorize(WRITE_ROLES)
  public void markSent(long periodId, long expectedVersion) {
    SettlementPeriod period =
        periods
            .findById(periodId)
            .orElseThrow(() -> new BusinessException("Die Abrechnungsperiode gibt es nicht."));
    if (period.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "settlement period " + periodId + " was changed meanwhile");
    }
    if (period.getStatus() != SettlementStatus.RELEASED) {
      throw new BusinessException(
          "Nur eine freigegebene Abrechnung kann abgeschlossen werden. Status: „"
              + PeriodStatusTransitions.germanName(period.getStatus())
              + "“.");
    }
    List<PartySettlement> parties =
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId);
    List<String> missing =
        parties.stream()
            .filter(p -> !isCurrent(p))
            .map(p -> composer.leaseNumber(p.getLeaseId()))
            .toList();
    if (!missing.isEmpty()) {
      throw new BusinessException(
          "Die Abrechnung kann erst abgeschlossen werden, wenn alle Schreiben erstellt sind."
              + " Es fehlen: "
              + String.join(", ", missing)
              + ".");
    }
    PeriodStatusTransitions.change(period, SettlementStatus.CLOSED);
    // recorded like SETTLEMENT_RELEASED and SETTLEMENT_REOPENED, so the period's history is
    // complete
    events.publishEvent(
        new AuditEvent(
            "SETTLEMENT_CLOSED",
            "SettlementPeriod",
            String.valueOf(periodId),
            SettlementEntity.currentUser(),
            clock.instant(),
            Map.of(
                "propertyId", String.valueOf(period.getPropertyId()),
                "year", String.valueOf(period.getYear()),
                "releaseNumber", Integer.toString(period.getReleaseNumber()),
                "letters", Integer.toString(parties.size()))));
  }

  private void create(PeriodData data, PartySettlement party) {
    SettlementPeriod period = data.period();
    List<SettlementLine> partyLines =
        lines.findByPartySettlementIdOrderByCostItemIdAsc(party.getId());
    Map<String, Object> model = composer.model(data, party, partyLines, LocalDate.now(clock));
    byte[] pdf = renderer.render(TEMPLATE, model);
    // F-46: every release gets its own file; earlier versions stay in the volume.
    String path = store.save(STORE_AREA, pdf, period.getId(), party.getLeaseId());
    party.recordLetter(path, period.getReleaseNumber());
  }

  private SettlementLetter load(SettlementPeriod period, PartySettlement party) {
    String leaseNumber = composer.leaseNumber(party.getLeaseId());
    return new SettlementLetter(
        party.getLeaseId(),
        party.getLetterVersion(),
        "Betriebskostenabrechnung %d %s V%d.pdf"
            .formatted(period.getYear(), safe(leaseNumber), party.getLetterVersion()),
        store.load(party.getPdfPath()));
  }

  private void audit(long periodId, String actor, Map<String, String> details) {
    // F-81: exports of personal and financial data are logged with user and time.
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "SettlementLetter", periodId, actor).withDetails(details));
  }

  /**
   * Spec 3.7: letters of anonymized tenants are a locked archive. A shared lease is anonymized only
   * with its last tenant, so the tenants count too, not only the lease.
   */
  private boolean isArchived(PartySettlement party) {
    return leases.isAnonymized(party.getLeaseId()) || composer.namesAnonymizedPerson(party);
  }

  /** Only administrators may open the archive (3.3.1). */
  private boolean mayOpen(PartySettlement party) {
    Authentication user = SecurityContextHolder.getContext().getAuthentication();
    boolean admin =
        user != null
            && user.getAuthorities().stream()
                .anyMatch(a -> Role.ADMIN.authority().equals(a.getAuthority()));
    return admin || !isArchived(party);
  }

  private static AccessDeniedException archived() {
    return new AccessDeniedException("archived letters are for administrators only");
  }

  /** Whether the party has the letter of the period's current release (F-46). */
  private static boolean isCurrent(PartySettlement party) {
    return party.getPdfPath() != null
        && Objects.equals(party.getLetterVersion(), party.getSettlementPeriod().getReleaseNumber());
  }

  private SettlementPeriod released(long periodId) {
    SettlementPeriod period =
        periods
            .findById(periodId)
            .orElseThrow(() -> new BusinessException("Die Abrechnungsperiode gibt es nicht."));
    if (!period.getStatus().isLocked()) {
      throw new BusinessException(
          "Schreiben gibt es erst nach der Freigabe der Abrechnung (Schritt 5).");
    }
    return period;
  }

  /** A released period that may still get letters: a closed one keeps the letters it has. */
  private SettlementPeriod openForLetters(long periodId) {
    SettlementPeriod period = released(periodId);
    if (period.getStatus() == SettlementStatus.CLOSED) {
      throw new BusinessException(
          "Die Abrechnung ist abgeschlossen. Es werden keine neuen Schreiben erstellt.");
    }
    return period;
  }

  private PartySettlement party(long periodId, long leaseId) {
    return partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
        .filter(p -> p.getLeaseId() == leaseId)
        .findFirst()
        .orElseThrow(() ->
            new BusinessException("Der Mietvertrag ist in dieser Abrechnung nicht enthalten."));
  }

  private static String safe(String name) {
    return name.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_");
  }
}

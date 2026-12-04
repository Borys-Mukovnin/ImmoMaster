package de.immomaster.admin.internal.deletion;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.lease.LeaseAnonymizationService;
import de.immomaster.masterdata.PersonService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The administrator's decision about a proposed deletion run (F-82, UC-15 steps 3 to 5): confirm it
 * and anonymize, or discard it.
 */
@Service
public class DeletionDecisionService {

  static final String ACTION = "DELETION_RUN_EXECUTED";

  private static final Logger log = LoggerFactory.getLogger(DeletionDecisionService.class);

  private final DeletionRunRepository runs;
  private final DueTenants dueTenants;
  private final PersonService persons;
  private final LeaseAnonymizationService leases;
  private final DeletionPostponementRepository postponements;
  private final ApplicationEventPublisher events;
  private final EntityManager em;
  private final Clock clock;

  DeletionDecisionService(
      DeletionRunRepository runs,
      DueTenants dueTenants,
      PersonService persons,
      LeaseAnonymizationService leases,
      DeletionPostponementRepository postponements,
      ApplicationEventPublisher events,
      EntityManager em,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this.runs = runs;
    this.dueTenants = dueTenants;
    this.persons = persons;
    this.leases = leases;
    this.postponements = postponements;
    this.events = events;
    this.em = em;
    this.clock = Clock.system(ZoneId.of(zone));
  }

  /**
   * What a confirmed run did.
   *
   * @param persons number of anonymized persons
   * @param leases number of anonymized leases
   * @param skipped number of selected persons who were not due any more
   * @param remaining number of persons who were not selected and stay on a new proposal list
   */
  public record Result(int persons, int leases, int skipped, int remaining) {}

  /**
   * Confirms a run and anonymizes the proposed persons and their leases, all or none. Persons who
   * are not due any more (e.g. a new lease or arrears) are skipped. Settlement letters stay stored;
   * the ledger removes the payers' data of the leases itself after the commit.
   *
   * @param runId the run
   * @param expectedVersion the version the administrator saw (F-85)
   * @param user the administrator's login
   * @return what was anonymized
   * @throws OptimisticLockingFailureException if the run was decided or its list was replaced in
   *     the meantime
   * @throws BusinessException with a German message if the run does not exist, the retention
   *     parameter is invalid or a person or lease of the list changed during the run
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public Result confirm(long runId, long expectedVersion, String user) {
    return confirm(runId, expectedVersion, null, user);
  }

  /**
   * Confirms the run for the selected persons only (UC-15: the administrator decides per person)
   * and anonymizes them as {@link #confirm(long, long, String)} does. The persons not selected stay
   * on a new proposal list with the same detection time, waiting for a later decision.
   *
   * @param runId the run
   * @param expectedVersion the version the administrator saw (F-85)
   * @param selected the persons to anonymize, all of them on the list; {@code null} for everyone
   * @param user the administrator's login
   * @return what was anonymized and how many persons are left on the list
   * @throws OptimisticLockingFailureException if the run was decided or its list was replaced in
   *     the meantime
   * @throws BusinessException with a German message if nobody or someone not on the list is
   *     selected, or as in {@link #confirm(long, long, String)}
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public Result confirm(long runId, long expectedVersion, Set<Long> selected, String user) {
    DeletionRun run = loadForDecision(runId, expectedVersion);
    Instant now = clock.instant();
    LocalDate today = LocalDate.now(clock);
    Set<Long> listed =
        run.getProposals().stream().map(DeletionProposal::personId).collect(Collectors.toSet());
    if (selected != null && !listed.containsAll(selected)) {
      throw new BusinessException("Eine ausgewählte Person steht nicht auf der Vorschlagsliste.");
    }
    Set<Long> proposed = selected == null ? listed : Set.copyOf(selected);
    if (proposed.isEmpty()) {
      throw new BusinessException("Bitte wählen Sie mindestens eine Person aus.");
    }
    List<DeletionProposal> due = dueTenants.findAmong(proposed, today);
    // The check has loaded the persons and leases. Forget them, so that a change made since is
    // waited for and read when they are locked below, and does not fail the whole run.
    em.clear();
    run = runs.findById(runId).orElseThrow();
    Set<Long> notSelected =
        listed.stream().filter(id -> !proposed.contains(id)).collect(Collectors.toSet());
    if (!notSelected.isEmpty()) {
      List<DeletionProposal> later = run.removeProposals(notSelected, now, user);
      runs.save(new DeletionRun(later, run.getDetectedAt(), now, user));
    }
    run.confirm(now, user);

    List<Long> leaseIds =
        due.stream().flatMap(p -> p.leaseIds().stream()).distinct().sorted().toList();
    List<Long> personIds = due.stream().map(DeletionProposal::personId).sorted().toList();
    leaseIds.forEach(id -> leases.anonymizeLease(id, today));
    personIds.forEach(id -> persons.anonymize(id, today));
    // Now that the persons are locked, nobody can add them to a lease any more. Someone may have
    // done so since the check above, also to an ended lease, and anonymizing can't be undone.
    if (!dueTenants.stillDueAfterLock(Set.copyOf(personIds), Set.copyOf(leaseIds), today)) {
      throw new BusinessException(
          "Eine Person oder ein Vertrag auf der Liste wurde gerade geändert. Bitte prüfen Sie die"
              + " Liste erneut.");
    }

    // An expired postponement may still hold a reason about the person.
    postponements.deleteByPersonIdIn(personIds);

    List<Long> skipped = proposed.stream().filter(id -> !personIds.contains(id)).sorted().toList();
    run.markExecuted(due, skipped);
    Result result =
        new Result(personIds.size(), leaseIds.size(), skipped.size(), notSelected.size());
    // Counts only (3.7): the audit log must not say who was anonymized.
    events.publishEvent(
        new AuditEvent(
            ACTION,
            "DeletionRun",
            Long.toString(runId),
            user,
            now,
            Map.of(
                "persons", Integer.toString(result.persons()),
                "leases", Integer.toString(result.leases()),
                "skipped", Integer.toString(result.skipped()),
                "remaining", Integer.toString(result.remaining()))));
    log.info("Deletion run {} executed: {}", runId, result);
    return result;
  }

  /**
   * Discards a run without anonymizing anyone. Whoever is still due is proposed again by the next
   * detection.
   *
   * @param runId the run
   * @param expectedVersion the version the administrator saw (F-85)
   * @param user the administrator's login
   * @throws OptimisticLockingFailureException if the run was decided or its list was replaced in
   *     the meantime
   * @throws BusinessException with a German message if the run does not exist
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void cancel(long runId, long expectedVersion, String user) {
    loadForDecision(runId, expectedVersion).cancel(clock.instant(), user);
  }

  private DeletionRun loadForDecision(long runId, long expectedVersion) {
    runs.lockRuns();
    DeletionRun run =
        runs.findById(runId)
            .orElseThrow(() -> new BusinessException("Diesen Löschlauf gibt es nicht."));
    if (run.getVersion() != expectedVersion || run.getStatus() != DeletionRunStatus.PROPOSED) {
      throw new OptimisticLockingFailureException("deletion run " + runId + " changed meanwhile");
    }
    return run;
  }
}

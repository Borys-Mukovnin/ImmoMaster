package de.immomaster.admin.internal.deletion;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Postpones the anonymization of a due former tenant, e.g. because of a pending court case (F-82,
 * UC-15: the administrator decides per person). Until the follow-up date the person is not
 * proposed; from that day on they are proposed again if still due. The reason stays out of the
 * audit log and the deletion runs, because it may describe the person's affairs (3.7).
 */
@Service
public class DeletionPostponementService {

  static final String POSTPONED = "DELETION_POSTPONED";
  static final String ENDED = "DELETION_POSTPONEMENT_ENDED";
  private static final String OBJECT_TYPE = "Person";

  private final DeletionPostponementRepository postponements;
  private final DeletionRunRepository runs;
  private final PersonService persons;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  DeletionPostponementService(
      DeletionPostponementRepository postponements,
      DeletionRunRepository runs,
      PersonService persons,
      ApplicationEventPublisher events,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this.postponements = postponements;
    this.runs = runs;
    this.persons = persons;
    this.events = events;
    this.clock = Clock.system(ZoneId.of(zone));
  }

  /**
   * A postponement in force, for the list.
   *
   * @param id the postponement
   * @param version for optimistic locking (F-85)
   * @param personId the person
   * @param name the person's display name
   * @param reason why the person is kept
   * @param followUpDate from this day on the person is proposed again
   */
  public record ActivePostponement(
      long id, long version, long personId, String name, String reason, LocalDate followUpDate) {}

  /**
   * Takes a person off the open proposal list until a follow-up date. If nobody is left on the
   * list, the run is closed.
   *
   * @param runId the open run the person is on
   * @param runVersion the version of the run the administrator saw (F-85)
   * @param personId the person
   * @param reason why, required, at most {@value DeletionPostponement#MAX_REASON_LENGTH} characters
   * @param followUpDate from this day on the person is proposed again; must be after today
   * @param user the administrator's login
   * @throws BusinessException with a German message if the input is invalid, the run does not exist
   *     or the person is not on its list
   * @throws OptimisticLockingFailureException if the run was decided or its list changed in the
   *     meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void postpone(
      long runId,
      long runVersion,
      long personId,
      String reason,
      LocalDate followUpDate,
      String user) {
    String text = reason == null ? "" : reason.strip();
    if (text.isEmpty()) {
      throw new BusinessException("Bitte geben Sie eine Begründung für die Zurückstellung an.");
    }
    if (text.length() > DeletionPostponement.MAX_REASON_LENGTH) {
      throw new BusinessException(
          "Die Begründung darf höchstens "
              + DeletionPostponement.MAX_REASON_LENGTH
              + " Zeichen lang sein.");
    }
    LocalDate today = LocalDate.now(clock);
    if (followUpDate == null || !followUpDate.isAfter(today)) {
      throw new BusinessException("Das Wiedervorlagedatum muss in der Zukunft liegen.");
    }
    runs.lockRuns();
    DeletionRun run =
        runs.findById(runId)
            .orElseThrow(() -> new BusinessException("Diesen Löschlauf gibt es nicht."));
    if (run.getVersion() != runVersion || run.getStatus() != DeletionRunStatus.PROPOSED) {
      throw new OptimisticLockingFailureException("deletion run " + runId + " changed meanwhile");
    }
    Instant now = clock.instant();
    if (run.removeProposals(Set.of(personId), now, user).isEmpty()) {
      throw new BusinessException("Diese Person steht nicht auf der Vorschlagsliste.");
    }
    if (run.getProposals().isEmpty()) {
      run.cancelAsObsolete(now, user);
    }
    postponements
        .findByPersonId(personId)
        .ifPresentOrElse(
            p -> p.change(text, followUpDate, now, user),
            () ->
                postponements.save(
                    new DeletionPostponement(personId, text, followUpDate, now, user)));
    // Without the reason (3.7).
    events.publishEvent(
        new AuditEvent(
            POSTPONED,
            OBJECT_TYPE,
            Long.toString(personId),
            user,
            now,
            Map.of("followUpDate", followUpDate.toString())));
  }

  /**
   * Ends a postponement early. The next detection proposes the person again if still due.
   *
   * @param postponementId the postponement
   * @param expectedVersion the version the administrator saw (F-85)
   * @param user the administrator's login
   * @throws BusinessException with a German message if there is no such postponement
   * @throws OptimisticLockingFailureException if it was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void end(long postponementId, long expectedVersion, String user) {
    runs.lockRuns();
    DeletionPostponement postponement =
        postponements
            .findById(postponementId)
            .orElseThrow(() -> new BusinessException("Diese Zurückstellung gibt es nicht mehr."));
    if (postponement.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "postponement " + postponementId + " changed meanwhile");
    }
    postponements.delete(postponement);
    events.publishEvent(
        new AuditEvent(
            ENDED,
            OBJECT_TYPE,
            Long.toString(postponement.getPersonId()),
            user,
            clock.instant(),
            Map.of()));
  }

  /**
   * Returns the postponements in force today.
   *
   * @return soonest follow-up date first
   */
  @Transactional(readOnly = true)
  @PreAuthorize("hasRole('ADMIN')")
  public List<ActivePostponement> active() {
    List<DeletionPostponement> list =
        postponements.findByFollowUpDateAfterOrderByFollowUpDateAscPersonIdAsc(
            LocalDate.now(clock));
    Map<Long, String> names =
        persons
            .findByIds(
                list.stream().map(DeletionPostponement::getPersonId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));
    return list.stream()
        .map(p ->
            new ActivePostponement(
                p.getId(),
                p.getVersion(),
                p.getPersonId(),
                names.getOrDefault(p.getPersonId(), "Person " + p.getPersonId()),
                p.getReason(),
                p.getFollowUpDate()))
        .toList();
  }
}

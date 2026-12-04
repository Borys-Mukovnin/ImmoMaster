package de.immomaster.admin.internal.deletion;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Detects former tenants who are due for anonymization and keeps them as a proposal for the
 * administrator (F-82, UC-15). Nothing is anonymized here, see {@link DeletionDecisionService}.
 */
@Service
public class DeletionRunService {

  /** User of the monthly job. */
  static final String SYSTEM = "system";

  private static final Logger log = LoggerFactory.getLogger(DeletionRunService.class);

  private final DeletionRunRepository runs;
  private final DueTenants dueTenants;
  private final DeletionPostponementRepository postponements;
  private final Clock clock;

  // "Today" is the day in the zone the job is scheduled in, independent of the server zone.
  @Autowired
  DeletionRunService(
      DeletionRunRepository runs,
      DueTenants dueTenants,
      DeletionPostponementRepository postponements,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this(runs, dueTenants, postponements, Clock.system(ZoneId.of(zone)));
  }

  DeletionRunService(
      DeletionRunRepository runs,
      DueTenants dueTenants,
      DeletionPostponementRepository postponements,
      Clock clock) {
    this.runs = runs;
    this.dueTenants = dueTenants;
    this.postponements = postponements;
    this.clock = clock;
  }

  /**
   * Detects who is due today and deletes the postponements that have run out. The result replaces
   * the proposals of an undecided run, so there is never more than one. If nobody is due, no run is
   * created and an undecided one is closed.
   *
   * @param user the login of the administrator, or "system"
   * @return the number of persons who are due
   * @throws de.immomaster.common.error.BusinessException with a German message if the retention
   *     parameter is invalid
   */
  @Transactional
  public int detect(String user) {
    runs.lockRuns();
    Instant now = clock.instant();
    LocalDate today = LocalDate.now(clock);
    // A postponement that has run out has no use any more, but its reason may describe the person
    // (3.7). Whoever is still due is proposed again below.
    postponements.deleteByFollowUpDateLessThanEqual(today);
    List<DeletionProposal> proposals = dueTenants.find(today);
    Optional<DeletionRun> open = openRun();
    if (proposals.isEmpty()) {
      open.ifPresent(run -> run.cancelAsObsolete(now, user));
    } else {
      open.ifPresentOrElse(
          run -> run.replaceProposals(proposals, now, user),
          () -> runs.save(new DeletionRun(proposals, now, user)));
    }
    log.info("Deletion run: {} former tenants are due for anonymization", proposals.size());
    return proposals.size();
  }

  /**
   * Returns the run that waits for the administrator.
   *
   * @return the run, or empty if there is none
   */
  @Transactional(readOnly = true)
  public Optional<DeletionRun> openRun() {
    return runs.findFirstByStatusOrderByIdDesc(DeletionRunStatus.PROPOSED);
  }

  /**
   * Returns all decided runs.
   *
   * @return newest first
   */
  @Transactional(readOnly = true)
  public List<DeletionRun> history() {
    return runs.findByStatusNotOrderByDetectedAtDescIdDesc(DeletionRunStatus.PROPOSED);
  }
}

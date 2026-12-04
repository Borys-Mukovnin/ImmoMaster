package de.immomaster.settlement.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Tells whether an input change was committed but its reset has not run yet (spec 2.3.3). Input
 * changes reset CALCULATED periods in {@link InputDataChangeListener}, after the change committed
 * and in its own transaction. Until then a period still shows CALCULATED with results from the old
 * data, and a release would freeze them.
 *
 * <p>Reads Spring Modulith's event publication registry: a publication to the listener is stored in
 * the transaction of the change and is completed by the listener. Only publications still on their
 * way count (published, processing, resubmitted). Failed ones are logged by the framework and would
 * otherwise block every release; those older than {@link #IN_FLIGHT_MINUTES} are left from a
 * restart and are not waited for either.
 */
@Component
class PendingInputResets {

  /** A reset waits for running calculations at most; older publications are not in flight. */
  static final int IN_FLIGHT_MINUTES = 10;

  private static final String LISTENER = InputDataChangeListener.class.getName() + ".%";

  private final JdbcTemplate jdbc;

  PendingInputResets(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** True if a committed input change still waits for its reset. */
  boolean any() {
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM event_publication WHERE completion_date IS NULL"
                + " AND status IN ('PUBLISHED', 'PROCESSING', 'RESUBMITTED')"
                + " AND listener_id LIKE ?"
                + " AND publication_date > now() - make_interval(mins => ?)",
            Integer.class,
            LISTENER,
            IN_FLIGHT_MINUTES);
    return count != null && count > 0;
  }
}

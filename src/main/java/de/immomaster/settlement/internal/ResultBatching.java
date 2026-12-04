package de.immomaster.settlement.internal;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;

/**
 * JDBC batching for writing the results of a settlement period (NF-22, T-30). A property with 50
 * parties has about 1,000 result rows; written one statement each, the round trips alone cost
 * seconds. The project sets no global batch size, so it is turned on only for the transactions that
 * write results.
 */
final class ResultBatching {

  /** Rows per JDBC batch. */
  static final int BATCH_SIZE = 100;

  private ResultBatching() {}

  /**
   * Turns on JDBC batching for the rest of the current transaction. The session ends with the
   * transaction (no open-in-view), so the setting does not leak into other requests. Envers writes
   * its audit rows (F-81) through the same session at commit, so they are batched too. Inserts of
   * entities with IDENTITY IDs stay single statements, as Hibernate needs each generated ID.
   *
   * @param entityManager the transaction-bound entity manager
   */
  static void forCurrentTransaction(EntityManager entityManager) {
    entityManager.unwrap(Session.class).setJdbcBatchSize(BATCH_SIZE);
  }
}

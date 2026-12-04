package de.immomaster.admin.internal.csvimport;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

/**
 * Keeps the persistence context small while the import writes many records in one transaction
 * (NF-25: 1,000 records including the dry run in at most 60 s). Every query of the other modules'
 * services auto-flushes and dirty-checks all managed entities, which grows quadratically with the
 * number of records. Flushing and clearing every {@link #SIZE} records keeps it linear; nothing is
 * committed, so the import stays all or nothing. The import only holds IDs, never entities.
 */
@Component
class WriteBatches {

  static final int SIZE = 20;

  private final EntityManager entityManager;

  WriteBatches(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /** Counts one written record and flushes and clears the context after each full batch. */
  void written(int count) {
    if (count % SIZE == 0) {
      entityManager.flush();
      entityManager.clear();
    }
  }
}

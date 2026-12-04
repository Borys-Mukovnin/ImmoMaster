package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** #246: lock persons before a lease references them. Commits for real; rows are removed after. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PersonLockForReferenceIntegrationTests {

  private static final LocalDate RUN_DAY = LocalDate.of(2026, 12, 1);

  @Autowired PersonService persons;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate transaction;

  private final List<Long> created = new ArrayList<>();
  private ExecutorService executor;

  @AfterEach
  void cleanUp() {
    if (executor != null) {
      executor.shutdownNow();
    }
    created.forEach(id -> {
      List<Integer> revs =
          jdbc.queryForList("SELECT rev FROM person_aud WHERE id = ?", Integer.class, id);
      jdbc.update("DELETE FROM person_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM person WHERE id = ?", id);
      revs.forEach(rev -> jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev));
    });
    SecurityContextHolder.clearContext();
  }

  private long person(String number) {
    long id =
        jdbc.queryForObject(
            "INSERT INTO person (person_number, last_name) VALUES (?, 'Sperrtest') RETURNING id",
            Long.class,
            number);
    created.add(id);
    return id;
  }

  /** Anonymizes as the deletion run does, in its own transaction held open until released. */
  private Future<Boolean> anonymizeHeldOpen(
      long id, CountDownLatch anonymized, CountDownLatch release) {
    return executor.submit(() -> {
      SecurityContextHolder.getContext()
          .setAuthentication(new TestingAuthenticationToken("admin", "x", "ROLE_ADMIN"));
      return transaction.execute(status -> {
        boolean done = persons.anonymize(id, RUN_DAY);
        anonymized.countDown();
        await(release);
        return done;
      });
    });
  }

  @Test
  @DisplayName("F-82: reloads a person that was loaded stale earlier in the same transaction")
  void reloadsStalePerson() {
    long id = person("L-246a");
    transaction.executeWithoutResult(status -> {
      assertThat(persons.findByIds(List.of(id)))
          .singleElement()
          .satisfies(p -> assertThat(p.anonymized()).isFalse());
      jdbc.update("UPDATE person SET anonymized_on = ? WHERE id = ?", RUN_DAY, id);
      assertThat(persons.lockForReference(List.of(id, 999_999_999L)))
          .singleElement()
          .satisfies(p -> assertThat(p.anonymized()).isTrue());
    });
  }

  @Test
  @DisplayName("F-82: while a deletion run anonymizes the person, the lock waits and then sees it")
  void waitsForDeletionRunAndSeesAnonymized() throws Exception {
    long id = person("L-246c");
    executor = Executors.newFixedThreadPool(2);
    CountDownLatch anonymized = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Future<Boolean> run = anonymizeHeldOpen(id, anonymized, release);
    assertThat(anonymized.await(10, TimeUnit.SECONDS)).isTrue();

    Future<List<PersonSummary>> lease =
        executor.submit(() -> transaction.execute(status -> persons.lockForReference(List.of(id))));
    assertThatThrownBy(() -> lease.get(1, TimeUnit.SECONDS))
        .as("waits for the deletion run")
        .isInstanceOf(TimeoutException.class);

    release.countDown();
    assertThat(run.get(10, TimeUnit.SECONDS)).isTrue();
    assertThat(lease.get(10, TimeUnit.SECONDS))
        .singleElement()
        .satisfies(p -> assertThat(p.anonymized()).isTrue());
  }

  @Test
  @DisplayName("F-82: a deletion run waits for a transaction that locked the person")
  void anonymizationWaitsForLock() throws Exception {
    long id = person("L-246b");
    executor = Executors.newFixedThreadPool(2);
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Future<?> lease =
        executor.submit(() ->
            transaction.executeWithoutResult(status -> {
              persons.lockForReference(List.of(id));
              locked.countDown();
              await(release);
            }));
    assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
    CountDownLatch anonymized = new CountDownLatch(1);
    Future<Boolean> run = anonymizeHeldOpen(id, anonymized, new CountDownLatch(0));

    assertThatThrownBy(() -> run.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
    release.countDown();
    lease.get(10, TimeUnit.SECONDS);
    assertThat(run.get(10, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  @DisplayName("F-82: without a read-write transaction the lock can't be held, so it is refused")
  void requiresReadWriteTransaction() {
    assertThatThrownBy(() -> persons.lockForReference(List.of(1L)))
        .isInstanceOf(IllegalTransactionStateException.class);
    TransactionTemplate readOnly = new TransactionTemplate(transaction.getTransactionManager());
    readOnly.setReadOnly(true);
    assertThatThrownBy(
            () -> readOnly.executeWithoutResult(s -> persons.lockForReference(List.of(1L))))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  /** Waits for the latch; fails the holding transaction if it never opens. */
  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(10, TimeUnit.SECONDS)) {
        throw new IllegalStateException("latch not released");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}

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

  @AfterEach
  void cleanUp() {
    created.forEach(id -> {
      jdbc.update("DELETE FROM person_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM person WHERE id = ?", id);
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

  @Test
  @DisplayName("F-82: returns the committed state, even if the person was loaded stale before")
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
  @DisplayName("F-82: a deletion run waits for a transaction that locked the person")
  void anonymizationWaitsForLock() throws Exception {
    long id = person("L-246b");
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> lease =
          executor.submit(() ->
              transaction.executeWithoutResult(status -> {
                persons.lockForReference(List.of(id));
                locked.countDown();
                await(release);
              }));
      assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
      Future<Boolean> run =
          executor.submit(() -> {
            SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("admin", "x", "ROLE_ADMIN"));
            return persons.anonymize(id, RUN_DAY);
          });

      assertThatThrownBy(() -> run.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
      release.countDown();
      lease.get(10, TimeUnit.SECONDS);
      assertThat(run.get(10, TimeUnit.SECONDS)).isTrue();
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("F-82: without a transaction the lock would end at once, so the call is refused")
  void requiresTransaction() {
    assertThatThrownBy(() -> persons.lockForReference(List.of(1L)))
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}

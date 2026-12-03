package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Concurrent saves of partial shares (BR-03, T-15). The DB constraint only covers full shares, so
 * the advisory lock of {@link OccupancyService#checkOccupancy} is what serialises them. Runs two
 * real transactions, so the data is committed and removed again after each test.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OccupancyServiceConcurrencyTests {

  private static final long PROPERTY = 8971;
  private static final long GARAGE = 8972;
  private static final long LEASE_A = 8973;
  private static final long LEASE_B = 8974;
  private static final BigDecimal SHARE = new BigDecimal("0.6");

  @Autowired OccupancyService occupancy;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  @BeforeEach
  void insertGarageAndLeases() {
    cleanUp();
    jdbc.update(
        "INSERT INTO property (id, name, street, house_number, postal_code, city)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, 'Parallelhaus', 'Teststraße', '31', '42651',"
            + " 'Solingen')",
        PROPERTY);
    jdbc.update(
        "INSERT INTO rental_unit (id, property_id, code, unit_type, living_area)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, ?, 'Garage_P', 'GARAGE', NULL)",
        GARAGE,
        PROPERTY);
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, 'V-P-A', 'GARAGE_PARKING', '2026-01-01', NULL,"
            + " FALSE), (?, 'V-P-B', 'GARAGE_PARKING', '2026-01-01', NULL, FALSE)",
        LEASE_A,
        LEASE_B);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM lease_unit WHERE rental_unit_id = ?", GARAGE);
    jdbc.update("DELETE FROM lease WHERE id IN (?, ?)", LEASE_A, LEASE_B);
    jdbc.update("DELETE FROM rental_unit WHERE id = ?", GARAGE);
    jdbc.update("DELETE FROM property WHERE id = ?", PROPERTY);
  }

  @Test
  @DisplayName("BR-03: two concurrent saves of 0.6 on the same unit: exactly one is rejected")
  void concurrentPartialSharesAreSerialised() throws Exception {
    CyclicBarrier start = new CyclicBarrier(2);
    CompletableFuture<Boolean> a = CompletableFuture.supplyAsync(() -> save(LEASE_A, start));
    CompletableFuture<Boolean> b = CompletableFuture.supplyAsync(() -> save(LEASE_B, start));

    List<Boolean> saved = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));

    assertThat(saved).containsExactlyInAnyOrder(true, false);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease_unit WHERE rental_unit_id = ?", Integer.class, GARAGE))
        .isEqualTo(1);
  }

  /** Checks and saves 0.6 of the garage; true if saved, false if rejected by the check. */
  private boolean save(long leaseId, CyclicBarrier start) {
    try {
      start.await(10, TimeUnit.SECONDS);
      return Boolean.TRUE.equals(
          tx.execute(status -> {
            occupancy.checkOccupancy(
                leaseId, List.of(new PlannedOccupancy(GARAGE, SHARE, DateRange.ofYear(2026))));
            jdbc.update(
                "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)"
                    + " VALUES (?, ?, ?, '2026-01-01')",
                leaseId,
                GARAGE,
                SHARE);
            // Holds the transaction open: without the lock the other save would now pass its
            // check against the uncommitted insert and commit as well.
            sleep();
            return true;
          }));
    } catch (OccupancyConflictException e) {
      return false;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static void sleep() {
    try {
      Thread.sleep(500);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}

package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.IllegalTransactionStateException;

/**
 * {@link OccupancyService#checkOccupancy} outside a transaction. Kept apart from {@link
 * OccupancyServiceIntegrationTests}: without a test transaction its fixture would be committed.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OccupancyServiceTransactionTests {

  @Autowired OccupancyService occupancy;

  @Test
  @DisplayName("F-16: the check needs the saving transaction (it locks the units until commit)")
  void checkNeedsTransaction() {
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(1L, BigDecimal.ONE, DateRange.ofYear(2020)))))
        .isInstanceOf(IllegalTransactionStateException.class);
  }
}

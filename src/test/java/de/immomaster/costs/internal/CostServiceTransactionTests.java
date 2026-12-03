package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelService;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The settlement pre-check (F-41) catches the cost data errors inside its own transaction and lists
 * them. These tests run without a test-managed transaction, so the real proxies decide whether a
 * caught error spoils the caller's transaction. Each test rolls back its own data.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@WithMockUser(roles = "CLERK")
class CostServiceTransactionTests {

  @Autowired CostService costs;
  @Autowired FuelService fuel;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private TransactionTemplate caller;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    caller = new TransactionTemplate(transactionManager);
  }

  private long property() {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
        Long.class);
  }

  @Test
  @DisplayName("F-41: a refused CO2 split leaves the caller's transaction usable")
  void co2ErrorKeepsCallerTransaction() {
    caller.executeWithoutResult(status -> {
      long propertyId = property();
      jdbc.update(
          "INSERT INTO co2_cost (property_id, year, amount, emissions_kg)"
              + " VALUES (?, 2025, 100, 50)",
          propertyId);

      assertThatThrownBy(() -> costs.co2CostSplit(propertyId, 2025))
          .isInstanceOf(BusinessException.class);
      assertThat(status.isRollbackOnly()).isFalse();
      status.setRollbackOnly(); // clean up
    });
  }

  @Test
  @DisplayName("F-41: fuel costs that cannot be calculated leave the caller's transaction usable")
  void fuelErrorKeepsCallerTransaction() {
    caller.executeWithoutResult(status -> {
      long propertyId = property();
      fuel.recordStockReading(
          propertyId,
          LocalDate.parse("2024-12-31"),
          new BigDecimal("100"),
          new BigDecimal("1000"),
          null,
          Money.of("50.00"));
      fuel.recordDelivery(
          propertyId,
          LocalDate.parse("2025-02-01"),
          null,
          new BigDecimal("100"),
          "kg",
          Money.of("50.00"));

      assertThatThrownBy(() -> costs.heatingCostSplit(propertyId, 2025))
          .isInstanceOf(BusinessException.class);
      assertThat(status.isRollbackOnly()).isFalse();
      status.setRollbackOnly(); // clean up
    });
  }
}

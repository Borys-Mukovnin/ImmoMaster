package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

/** Settlement periods (F-40) against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "CLERK")
class SettlementServiceTests {

  @Autowired SettlementService settlements;
  @Autowired JdbcTemplate jdbc;

  private long propertyId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
  }

  @Test
  @DisplayName("F-40: a new period covers the calendar year (R-01) and starts OPEN")
  void createPeriod() {
    long id = settlements.createPeriod(propertyId, 2025);
    SettlementPeriodSummary period = settlements.findPeriod(id).orElseThrow();
    assertThat(period.propertyId()).isEqualTo(propertyId);
    assertThat(period.year()).isEqualTo(2025);
    assertThat(period.period()).isEqualTo(DateRange.ofYear(2025));
    assertThat(period.status()).isEqualTo(SettlementStatus.OPEN);
    assertThat(period.releaseNumber()).isZero();
    assertThat(period.releasedAt()).isNull();
    assertThat(settlements.findPeriod(propertyId, 2025)).contains(period);
    assertThat(settlements.findPeriod(propertyId, 2024)).isEmpty();
    assertThat(settlements.findPeriod(-1)).isEmpty();
  }

  @Test
  @DisplayName("F-40: a second period for the same property and year is rejected")
  void duplicate() {
    settlements.createPeriod(propertyId, 2025);
    assertThatThrownBy(() -> settlements.createPeriod(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gibt es schon eine Abrechnungsperiode 2025");
  }

  @Test
  @DisplayName("F-40: unknown property and years out of range are rejected with German messages")
  void validation() {
    assertThatThrownBy(() -> settlements.createPeriod(-1, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Liegenschaft wurde nicht gefunden");
    assertThatThrownBy(() -> settlements.createPeriod(propertyId, 1999))
        .hasMessageContaining("zwischen 2000 und 2100");
    assertThatThrownBy(() -> settlements.createPeriod(propertyId, 2101))
        .hasMessageContaining("zwischen 2000 und 2100");
  }

  @Test
  @DisplayName("F-40: the periods of a property are listed newest year first")
  void periodsOf() {
    settlements.createPeriod(propertyId, 2024);
    settlements.createPeriod(propertyId, 2025);
    assertThat(settlements.periodsOf(propertyId))
        .extracting(SettlementPeriodSummary::year)
        .containsExactly(2025, 2024);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-40: management may read periods but not create them (3.3.1)")
  void managementReadOnly() {
    assertThat(settlements.periodsOf(propertyId)).isEmpty();
    assertThatThrownBy(() -> settlements.createPeriod(propertyId, 2025))
        .isInstanceOf(AccessDeniedException.class);
  }
}

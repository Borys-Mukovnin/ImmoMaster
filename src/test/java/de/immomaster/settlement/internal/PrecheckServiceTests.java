package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.InMemoryCostService;
import de.immomaster.settlement.PrecheckCheck;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * The pre-check service (F-41) with the real lease and masterdata APIs and the database, on {@code
 * settlement/precheck.sql}; cost data from an {@link InMemoryCostService}. Rolled back.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, PrecheckServiceTests.CostData.class})
@Transactional
@Sql("/settlement/precheck.sql")
@WithMockUser(username = "clerk", roles = "CLERK")
class PrecheckServiceTests {

  private static final long PROPERTY = 9401;
  private static final long FEST_PROPERTY = 9402;
  private static final String WARNING = "INVOICES:none:9451";
  private static final Instant NOW = Instant.parse("2026-03-02T09:00:00Z");

  @TestConfiguration(proxyBeanMethods = false)
  static class CostData {
    @Bean
    @Primary
    CostService costService() {
      return new InMemoryCostService()
          .withDegreeDayTable(new DegreeDayTable(2020, perMille()))
          .withCostItems(
              item(9450, PROPERTY, "Grundsteuer", AllocationMethod.NHN, 1, "500.00"),
              item(9451, PROPERTY, "Gartenpflege", AllocationMethod.NHN, 0, "0"),
              item(9452, FEST_PROPERTY, "Hauswart", AllocationMethod.FEST, 1, "200.00"));
    }

    @Bean
    Clock clock() {
      return Clock.fixed(NOW, ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired PrecheckService precheck;
  @Autowired SettlementPeriodRepository periods;
  @Autowired EntityManager em;

  private SettlementPeriod period;

  @BeforeEach
  void openPeriods() {
    period = periods.save(new SettlementPeriod(PROPERTY, 2025, DateRange.ofYear(2025)));
  }

  @Test
  @DisplayName("F-41: the checklist uses the leases and units of the property")
  void checklistOfPeriod() {
    PrecheckResult result = precheck.precheck(period.getId());

    assertThat(result.errors()).isEmpty();
    assertThat(result.warnings()).extracting(PrecheckItem::key).containsExactly(WARNING);
    assertThat(result.items())
        .filteredOn(i -> i.check() == PrecheckCheck.USAGE_DATA)
        .extracting(PrecheckItem::status)
        .containsExactly(PrecheckStatus.OK);
    assertThat(result.canCalculate()).isFalse();
  }

  @Test
  @DisplayName("F-41: an unconfirmed warning refuses the calculation")
  void unconfirmedWarningRefuses() {
    assertThatThrownBy(() -> precheck.requireCalculable(period.getId()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Eine Warnung der Vorprüfung ist noch nicht bestätigt.");
  }

  @Test
  @DisplayName("F-41: confirmed warnings are stored with the period and allow the calculation")
  void confirmationIsStored() {
    precheck.confirmWarnings(period.getId(), List.of(WARNING));
    em.flush();
    em.clear();

    SettlementPeriod stored = periods.findById(period.getId()).orElseThrow();
    assertThat(stored.getPrecheckConfirmedWarnings()).containsExactly(WARNING);
    assertThat(stored.getPrecheckConfirmedBy()).isEqualTo("clerk");
    assertThat(stored.getPrecheckConfirmedAt()).isEqualTo(NOW);
    assertThat(precheck.requireCalculable(period.getId()).canCalculate()).isTrue();
  }

  @Test
  @DisplayName("F-41: confirming an empty list withdraws the confirmations")
  void confirmationCanBeWithdrawn() {
    precheck.confirmWarnings(period.getId(), List.of(WARNING));
    precheck.confirmWarnings(period.getId(), List.of());
    em.flush();
    em.clear();

    assertThat(periods.findById(period.getId()).orElseThrow().getPrecheckConfirmedWarnings())
        .isEmpty();
  }

  @Test
  @DisplayName("F-41: a key that is no current warning is rejected (data changed meanwhile)")
  void unknownKeyIsRejected() {
    assertThatThrownBy(() -> precheck.confirmWarnings(period.getId(), List.of("INVOICES:1")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("haben sich geändert");
  }

  @Test
  @DisplayName("F-41: warnings of a released period cannot be confirmed")
  void releasedPeriodIsLocked() {
    period.setStatus(SettlementStatus.CALCULATED);
    period.recordControlTotals(true);
    period.markReleased(NOW, "clerk");

    assertThatThrownBy(() -> precheck.confirmWarnings(period.getId(), List.of(WARNING)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("freigegeben");
  }

  @Test
  @DisplayName("F-41: an error refuses the calculation even with all warnings confirmed")
  void errorRefuses() {
    SettlementPeriod fest =
        periods.save(new SettlementPeriod(FEST_PROPERTY, 2025, DateRange.ofYear(2025)));

    assertThat(precheck.precheck(fest.getId()).errors())
        .extracting(PrecheckItem::key)
        .containsExactly("ALLOCATION_KEYS:9452");
    assertThatThrownBy(() -> precheck.requireCalculable(fest.getId()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Vorprüfung hat einen Fehler. Bitte erst die Daten korrigieren.");
  }

  @Test
  @DisplayName("F-41: the status per property and year is available before a period exists (#45)")
  void precheckWithoutPeriod() {
    PrecheckResult result = precheck.precheck(FEST_PROPERTY, 2025);

    assertThat(result.period()).isEqualTo(DateRange.ofYear(2025));
    assertThat(result.confirmedWarnings()).isEmpty();
    assertThat(result.errors()).hasSize(1);
    assertThat(precheck.precheck(PROPERTY, 2025).warnings()).hasSize(1);
  }

  @Test
  @DisplayName("F-41: unknown property or period gives a German message")
  void unknownPropertyOrPeriod() {
    assertThatThrownBy(() -> precheck.precheck(999_999L, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Liegenschaft wurde nicht gefunden.");
    assertThatThrownBy(() -> precheck.precheck(999_999L))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Abrechnungsperiode wurde nicht gefunden.");
  }

  @Test
  @WithMockUser(username = "boss", roles = "MANAGEMENT")
  @DisplayName("F-41: management may view the pre-check but not confirm warnings")
  void managementReadsOnly() {
    assertThat(precheck.precheck(period.getId()).warnings()).hasSize(1);
    assertThatThrownBy(() -> precheck.confirmWarnings(period.getId(), Set.of(WARNING)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> precheck.requireCalculable(period.getId()))
        .isInstanceOf(AccessDeniedException.class);
  }

  private static List<BigDecimal> perMille() {
    return List.of(
            "170", "150", "130", "80", "40", "13.33", "13.33", "13.34", "30", "80", "120", "160")
        .stream()
        .map(BigDecimal::new)
        .toList();
  }

  private static CostItemSummary item(
      long id, long property, String name, AllocationMethod method, int invoices, String amount) {
    return new CostItemSummary(
        id,
        property,
        2025,
        1,
        name,
        3,
        true,
        false,
        name,
        null,
        null,
        null,
        method.name(),
        method.name(),
        method,
        BigDecimal.ONE,
        invoices,
        Money.of(amount));
  }
}

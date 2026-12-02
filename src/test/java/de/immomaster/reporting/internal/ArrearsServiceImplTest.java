package de.immomaster.reporting.internal;

import static de.immomaster.reporting.internal.ArrearsLevelsTest.open;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.lease.RentComponentType;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.LedgerService;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.internal.query.ArrearsQueries;
import de.immomaster.reporting.internal.query.ArrearsQueries.LeaseLabel;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** F-61 / E-23 with a mocked {@link LedgerService}: amounts only come from the ledger. */
class ArrearsServiceImplTest {

  private static final long PROPERTY_A = 1;
  private static final long PROPERTY_B = 2;
  private static final YearMonth NOV = YearMonth.of(2025, 11);
  private static final YearMonth DEC = YearMonth.of(2025, 12);
  private static final LocalDate NOV_DUE = LocalDate.of(2025, 11, 5);
  private static final LocalDate DEC_DUE = LocalDate.of(2025, 12, 3);
  private static final LocalDate REFERENCE_DATE = LocalDate.of(2025, 12, 10);

  private final LedgerService ledger = mock(LedgerService.class);
  private final LeaseService leases = mock(LeaseService.class);
  private final ArrearsQueries queries = mock(ArrearsQueries.class);
  private SystemParameters parameters =
      SystemParameters.of(
          Map.of(
              ArrearsEvaluator.NOTICE_DAYS, "5",
              ArrearsEvaluator.WARNING_MONTHLY_RENTS, "1"));

  @BeforeEach
  void labels() {
    when(queries.leaseLabels(anyCollection(), any()))
        .thenReturn(
            Map.of(
                10L, new LeaseLabel(10, "V-10", null, "Mieter10", "OG1_L"),
                11L, new LeaseLabel(11, "V-11", null, "Mieter11", "EG_L"),
                20L, new LeaseLabel(20, "V-20", LocalDate.of(2025, 11, 30), "Mieter20", "B1")));
  }

  @Test
  @DisplayName(
      "F-61: all active properties, levels per lease, kritisch first, then by amount; leases in"
          + " the grace period are left out")
  void allPropertiesOrdered() {
    when(queries.propertyIds(null)).thenReturn(List.of(PROPERTY_A, PROPERTY_B));
    when(ledger.arrearsOfProperty(PROPERTY_A, REFERENCE_DATE))
        .thenReturn(
            List.of(
                arrears(10, open(NOV, NOV_DUE, "30.00")),
                // Only December open, due 7 days ago but the 5-day grace has passed → Warnung.
                arrears(11, open(DEC, DEC_DUE, "650.00"))));
    when(ledger.arrearsOfProperty(PROPERTY_B, REFERENCE_DATE))
        .thenReturn(
            List.of(arrears(20, open(NOV, NOV_DUE, "700.00"), open(DEC, DEC_DUE, "700.00"))));
    rent(10, "650.00");
    rent(11, "650.00");
    // Lease 20 ended on 30.11.: the rent of its last day applies.
    rent(20, NOV, "700.00");

    List<ArrearsEntry> result = service().arrears(null, REFERENCE_DATE);

    assertThat(result)
        .extracting(
            ArrearsEntry::leaseNumber,
            ArrearsEntry::propertyId,
            ArrearsEntry::partyName,
            ArrearsEntry::unitCodes,
            ArrearsEntry::amount,
            ArrearsEntry::oldestOpenDueDate,
            ArrearsEntry::level)
        .containsExactly(
            tuple(
                "V-20",
                PROPERTY_B,
                "Mieter20",
                "B1",
                Money.of("1400.00"),
                NOV_DUE,
                AlertLevel.CRITICAL),
            tuple(
                "V-11",
                PROPERTY_A,
                "Mieter11",
                "EG_L",
                Money.of("650.00"),
                DEC_DUE,
                AlertLevel.WARNING),
            tuple(
                "V-10",
                PROPERTY_A,
                "Mieter10",
                "OG1_L",
                Money.of("30.00"),
                NOV_DUE,
                AlertLevel.INFO));
  }

  @Test
  @DisplayName("F-61: within a level by amount (highest first), then by lease number")
  void orderWithinLevel() {
    when(queries.propertyIds(null)).thenReturn(List.of(PROPERTY_A, PROPERTY_B));
    when(ledger.arrearsOfProperty(PROPERTY_A, REFERENCE_DATE))
        .thenReturn(
            List.of(
                arrears(11, open(NOV, NOV_DUE, "30.00")),
                arrears(10, open(NOV, NOV_DUE, "30.00"))));
    when(ledger.arrearsOfProperty(PROPERTY_B, REFERENCE_DATE))
        .thenReturn(List.of(arrears(20, open(NOV, NOV_DUE, "40.00"))));
    rent(10, "650.00");
    rent(11, "650.00");
    rent(20, NOV, "700.00");

    assertThat(service().arrears(null, REFERENCE_DATE))
        .extracting(ArrearsEntry::leaseNumber, ArrearsEntry::level)
        .containsExactly(
            tuple("V-20", AlertLevel.INFO),
            tuple("V-10", AlertLevel.INFO),
            tuple("V-11", AlertLevel.INFO));
  }

  @Test
  @DisplayName("F-61: a given property only asks the ledger about that property")
  void oneProperty() {
    when(queries.propertyIds(PROPERTY_A)).thenReturn(List.of(PROPERTY_A));
    when(ledger.arrearsOfProperty(PROPERTY_A, REFERENCE_DATE)).thenReturn(List.of());

    assertThat(service().arrears(PROPERTY_A, REFERENCE_DATE)).isEmpty();
    verify(ledger, never()).arrearsOfProperty(PROPERTY_B, REFERENCE_DATE);
  }

  @Test
  @DisplayName(
      "R-14: the monthly rent is the gross rent valid on the reference date (rent increase within"
          + " the month)")
  void rentValidOnReferenceDate() {
    when(queries.propertyIds(null)).thenReturn(List.of(PROPERTY_A));
    when(ledger.arrearsOfProperty(PROPERTY_A, REFERENCE_DATE))
        .thenReturn(List.of(arrears(11, open(NOV, NOV_DUE, "650.00"))));
    DateRange beforeIncrease = DateRange.of(DEC.atDay(1), DEC.atDay(9));
    DateRange afterIncrease = DateRange.of(DEC.atDay(10), DEC.atEndOfMonth());
    when(leases.rentComponentsFor(11, DEC))
        .thenReturn(
            List.of(
                component(RentComponentType.BASE_RENT, "500.00", beforeIncrease),
                component(RentComponentType.PREPAYMENT_OPERATING, "150.00", beforeIncrease),
                component(RentComponentType.BASE_RENT, "550.00", afterIncrease),
                component(RentComponentType.PREPAYMENT_OPERATING, "150.00", afterIncrease)));

    // 650 open < 700 current gross rent → only Hinweis.
    assertThat(service().arrears(null, REFERENCE_DATE))
        .extracting(ArrearsEntry::level)
        .containsExactly(AlertLevel.INFO);
  }

  @Test
  @DisplayName("R-14: after the lease end the gross rent of its last day applies")
  void rentOfEndedLease() {
    when(queries.propertyIds(null)).thenReturn(List.of(PROPERTY_B));
    when(ledger.arrearsOfProperty(PROPERTY_B, REFERENCE_DATE))
        .thenReturn(List.of(arrears(20, open(NOV, NOV_DUE, "700.00"))));
    rent(20, NOV, "700.00");

    assertThat(service().arrears(null, REFERENCE_DATE))
        .extracting(ArrearsEntry::level)
        .containsExactly(AlertLevel.WARNING);
    verify(leases, never()).rentComponentsFor(20, DEC);
  }

  @Test
  @DisplayName("E-23: the thresholds are read from the system parameters on every call")
  void thresholdsFromParameters() {
    parameters =
        SystemParameters.of(
            Map.of(
                ArrearsEvaluator.NOTICE_DAYS, "10",
                ArrearsEvaluator.WARNING_MONTHLY_RENTS, "1"));
    when(queries.propertyIds(null)).thenReturn(List.of(PROPERTY_A));
    when(ledger.arrearsOfProperty(PROPERTY_A, REFERENCE_DATE))
        .thenReturn(List.of(arrears(11, open(DEC, DEC_DUE, "650.00"))));
    rent(11, "650.00");

    // December due 7 days ago: within a 10-day grace period.
    assertThat(service().arrears(null, REFERENCE_DATE)).isEmpty();
  }

  private ArrearsServiceImpl service() {
    return new ArrearsServiceImpl(new ArrearsEvaluator(ledger, leases, queries, parameters));
  }

  private void rent(long leaseId, String amount) {
    rent(leaseId, DEC, amount);
  }

  private void rent(long leaseId, YearMonth month, String amount) {
    when(leases.rentComponentsFor(leaseId, month))
        .thenReturn(
            List.of(component(RentComponentType.BASE_RENT, amount, DateRange.ofMonth(month))));
  }

  private static MonthlyRentComponent component(
      RentComponentType type, String amount, DateRange validWithinMonth) {
    return new MonthlyRentComponent(type, Money.of(amount), null, validWithinMonth);
  }

  private static Arrears arrears(long leaseId, ArrearsItem... items) {
    return new Arrears(leaseId, REFERENCE_DATE, List.of(items));
  }
}

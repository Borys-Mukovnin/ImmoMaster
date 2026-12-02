package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.lease.RentComponentType;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MonthlyChargesTest {

  private static final YearMonth MARCH = YearMonth.of(2025, 3);

  @Test
  @DisplayName("R-10/E-04: lease from 15.03. pays 17/31 of the monthly amount, days inclusive")
  void partialFirstMonth() {
    Map<ChargeType, Money> amounts =
        MonthlyCharges.amounts(
            MARCH, List.of(component(RentComponentType.BASE_RENT, "500", 15, 31, MARCH)));

    // 500 × 17 / 31 = 274.1935… → 274.19
    assertThat(amounts).containsExactly(Map.entry(ChargeType.BASE_RENT, Money.of("274.19")));
  }

  @Test
  @DisplayName("R-10: February of a leap year has 29 days (15.–29.02.2024 = 15/29)")
  void leapYearFebruary() {
    YearMonth february = YearMonth.of(2024, 2);
    Map<ChargeType, Money> amounts =
        MonthlyCharges.amounts(
            february, List.of(component(RentComponentType.BASE_RENT, "290", 15, 29, february)));

    assertThat(amounts.get(ChargeType.BASE_RENT)).isEqualTo(Money.of("150.00"));
  }

  @Test
  @DisplayName("R-10/R-12: a change mid-month adds both parts unrounded, rounded once at the end")
  void changeWithinMonth() {
    Map<ChargeType, Money> amounts =
        MonthlyCharges.amounts(
            MARCH,
            List.of(
                component(RentComponentType.BASE_RENT, "500", 1, 15, MARCH),
                component(RentComponentType.BASE_RENT, "520", 16, 31, MARCH),
                component(RentComponentType.PREPAYMENT_OPERATING, "100", 1, 15, MARCH),
                component(RentComponentType.PREPAYMENT_OPERATING, "110", 16, 31, MARCH)));

    // 500 × 15/31 + 520 × 16/31 = 241.935… + 268.387… = 510.3225… → 510.32
    assertThat(amounts.get(ChargeType.BASE_RENT)).isEqualTo(Money.of("510.32"));
    // 100 × 15/31 + 110 × 16/31 = 48.387… + 56.774… = 105.1612… → 105.16
    assertThat(amounts.get(ChargeType.PREPAYMENT_OPERATING)).isEqualTo(Money.of("105.16"));
  }

  @Test
  @DisplayName("E-17: one line per type; several additional rents add up; 0 amounts stay")
  void oneLinePerType() {
    Map<ChargeType, Money> amounts =
        MonthlyCharges.amounts(
            MARCH,
            List.of(
                component(RentComponentType.BASE_RENT, "360", 1, 31, MARCH),
                component(RentComponentType.ADDITIONAL_RENT, "40", 1, 31, MARCH),
                component(RentComponentType.ADDITIONAL_RENT, "17.50", 1, 31, MARCH),
                component(RentComponentType.PREPAYMENT_UTILITIES, "0", 1, 31, MARCH)));

    assertThat(amounts)
        .containsExactly(
            Map.entry(ChargeType.BASE_RENT, Money.of("360")),
            Map.entry(ChargeType.ADDITIONAL_RENT, Money.of("57.50")),
            Map.entry(ChargeType.PREPAYMENT_UTILITIES, Money.ZERO));
    assertThat(MonthlyCharges.amounts(MARCH, List.of())).isEmpty();
  }

  @Test
  @DisplayName(
      "F-20: due on the 3rd working day, or the first working day from a later lease start on")
  void dueDate() {
    assertThat(MonthlyCharges.dueDate(MARCH, LocalDate.of(2020, 1, 1)))
        .isEqualTo(LocalDate.of(2025, 3, 5));
    assertThat(MonthlyCharges.dueDate(MARCH, LocalDate.of(2025, 3, 12)))
        .as("Wednesday")
        .isEqualTo(LocalDate.of(2025, 3, 12));
    assertThat(MonthlyCharges.dueDate(MARCH, LocalDate.of(2025, 3, 15)))
        .as("Saturday -> Monday")
        .isEqualTo(LocalDate.of(2025, 3, 17));
    assertThat(MonthlyCharges.dueDate(YearMonth.of(2025, 12), LocalDate.of(2025, 12, 25)))
        .as("Christmas -> 29.12. (26.12. holiday, then weekend)")
        .isEqualTo(LocalDate.of(2025, 12, 29));
    assertThat(MonthlyCharges.dueDate(MARCH, LocalDate.of(2025, 3, 3)))
        .isEqualTo(LocalDate.of(2025, 3, 5));
  }

  private static MonthlyRentComponent component(
      RentComponentType type, String amount, int fromDay, int toDay, YearMonth month) {
    return new MonthlyRentComponent(
        type, Money.of(amount), null, DateRange.of(month.atDay(fromDay), month.atDay(toDay)));
  }
}

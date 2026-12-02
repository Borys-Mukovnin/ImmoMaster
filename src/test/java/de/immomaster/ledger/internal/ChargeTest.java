package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChargeTest {

  private static final YearMonth MONTH = YearMonth.of(2025, 3);
  private static final LocalDate DUE = LocalDate.of(2025, 3, 5);

  @Test
  @DisplayName("F-20/BR-09: monthly charges are >= 0, in cents and of a rent component type")
  void monthlyChargeRules() {
    Charge charge = Charge.monthly(7, MONTH, DUE, ChargeType.BASE_RENT, Money.of("274.19"));
    assertThat(charge.getOrigin()).isEqualTo(ChargeOrigin.MONTHLY);
    assertThat(charge.getMonth()).isEqualTo(MONTH);
    assertThat(
            Charge.monthly(7, MONTH, DUE, ChargeType.PREPAYMENT_UTILITIES, Money.ZERO).getAmount())
        .isEqualTo(Money.ZERO);

    assertThatThrownBy(() -> Charge.monthly(7, MONTH, DUE, ChargeType.BASE_RENT, Money.of("-1")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> Charge.monthly(7, MONTH, DUE, ChargeType.BASE_RENT, Money.of("274.1935")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> Charge.monthly(7, MONTH, DUE, ChargeType.SETTLEMENT_BALANCE, Money.of("10")))
        .isInstanceOf(IllegalArgumentException.class);
  }
}

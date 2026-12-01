package de.immomaster.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  @DisplayName("creates amounts from BigDecimal, string and cents")
  void factories() {
    assertThat(Money.of(new BigDecimal("12.5")).amount()).isEqualByComparingTo("12.50");
    assertThat(Money.of("1234.56")).isEqualTo(Money.ofCents(123456));
    assertThat(Money.ZERO.isZero()).isTrue();
    assertThatThrownBy(() -> Money.of((BigDecimal) null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Money.of("abc")).isInstanceOf(NumberFormatException.class);
  }

  @Test
  @DisplayName("adds, subtracts, negates and sums without rounding")
  void arithmetic() {
    Money a = Money.of("10.005");
    Money b = Money.of("0.001");
    assertThat(a.plus(b).amount()).isEqualByComparingTo("10.006");
    assertThat(a.minus(b).amount()).isEqualByComparingTo("10.004");
    assertThat(a.negate().amount()).isEqualByComparingTo("-10.005");
    assertThat(a.negate().abs()).isEqualTo(a);
    assertThat(a.abs()).isSameAs(a);
    assertThat(Money.sum(List.of(a, b, Money.of("-0.006")))).isEqualTo(Money.of("10"));
    assertThat(Money.sum(List.of())).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("multiplies exactly")
  void times() {
    assertThat(Money.of("100.00").times(new BigDecimal("0.3333")).amount())
        .isEqualByComparingTo("33.33");
    assertThat(Money.of("650.00").times(12)).isEqualTo(Money.of("7800"));
  }

  @Test
  @DisplayName("R-12: divisions keep 10 decimal places, HALF_UP")
  void divisionKeepsIntermediatePrecision() {
    Money perDay = Money.of("100.00").dividedBy(3);
    assertThat(perDay.amount()).isEqualByComparingTo("33.3333333333");
    assertThat(perDay.amount().scale()).isEqualTo(Money.INTERMEDIATE_SCALE);
    assertThat(Money.of("2").dividedBy(new BigDecimal("3")).amount())
        .isEqualByComparingTo("0.6666666667");
    assertThatThrownBy(() -> Money.of("1").dividedBy(0)).isInstanceOf(ArithmeticException.class);
  }

  @Test
  @DisplayName("R-10: pro-rata month amount = monthly amount × used days / month days")
  void proRataMonth() {
    // 650 € base rent, move-in on 17 June: 14 of 30 days
    Money proRata = Money.of("650.00").times(14).dividedBy(30);
    assertThat(proRata.amount()).isEqualByComparingTo("303.3333333333");
    assertThat(proRata.rounded()).isEqualTo(Money.of("303.33"));
  }

  @Test
  @DisplayName("R-12: rounds commercially (HALF_UP) to 2 places only when asked")
  void roundsHalfUp() {
    assertThat(Money.of("0.005").rounded().amount()).isEqualByComparingTo("0.01");
    assertThat(Money.of("0.0049999").rounded().amount()).isEqualByComparingTo("0.00");
    assertThat(Money.of("-0.005").rounded().amount()).isEqualByComparingTo("-0.01");
    assertThat(Money.of("2.5").rounded().amount().scale()).isEqualTo(2);
  }

  @Test
  @DisplayName("R-12: total = rounded sum of unrounded shares, not sum of rounded shares")
  void sumOfUnroundedShares() {
    Money share = Money.of("100.00").dividedBy(3);
    Money total = Money.sum(List.of(share, share, share)).rounded();
    Money sumOfRounded = share.rounded().times(3);
    assertThat(total).isEqualTo(Money.of("100.00"));
    assertThat(sumOfRounded).isEqualTo(Money.of("99.99"));
  }

  @Test
  @DisplayName("compares and tests the sign")
  void comparisons() {
    Money one = Money.of("1");
    Money two = Money.of("2");
    assertThat(one.isLessThan(two)).isTrue();
    assertThat(two.isGreaterThan(one)).isTrue();
    assertThat(one.isGreaterThan(one)).isFalse();
    assertThat(one.isPositive()).isTrue();
    assertThat(one.negate().isNegative()).isTrue();
    assertThat(Money.ZERO.isPositive()).isFalse();
    assertThat(Money.ZERO.isNegative()).isFalse();
    assertThat(one.compareTo(two)).isNegative();
  }

  @Test
  @DisplayName("equality ignores the scale")
  void equalityIgnoresScale() {
    assertThat(Money.of("1.5")).isEqualTo(Money.of("1.50")).hasSameHashCodeAs(Money.of("1.500"));
    assertThat(Money.of("0")).isEqualTo(Money.of("0.00")).hasSameHashCodeAs(Money.of("0.000"));
    assertThat(Money.of("1.5")).isNotEqualTo(Money.of("1.51")).isNotEqualTo("1.5");
  }

  @Test
  @DisplayName("formats German with rounding and euro sign")
  void formatsGerman() {
    assertThat(Money.of("1234.565").format()).isEqualTo("1.234,57 €");
    assertThat(Money.of("-0.5").format()).isEqualTo("-0,50 €");
    assertThat(Money.ZERO.format()).isEqualTo("0,00 €");
    assertThat(Money.of("-0.001").format()).isEqualTo("0,00 €");
    assertThat(Money.of("1234.5").toString()).isEqualTo("1234.5");
  }

  @Test
  @DisplayName("JPA converter maps to and from NUMERIC without rounding")
  void converter() {
    MoneyConverter converter = new MoneyConverter();
    assertThat(converter.convertToDatabaseColumn(Money.of("1.2345")))
        .isEqualByComparingTo("1.2345");
    assertThat(converter.convertToEntityAttribute(new BigDecimal("7.10")))
        .isEqualTo(Money.of("7.1"));
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }
}

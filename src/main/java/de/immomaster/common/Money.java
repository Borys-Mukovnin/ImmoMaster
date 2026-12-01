package de.immomaster.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Objects;

/**
 * An amount of money in euros (glossary: Geldbetrag). Wraps a {@link BigDecimal} and keeps the full
 * precision of intermediate results; it is rounded only on output or booking via {@link #rounded()}
 * (R-12: at least 10 decimal places internally, HALF_UP to 2 places at the end).
 *
 * <p>Equality is numeric: {@code 1.5} equals {@code 1.50}. Instances are immutable.
 */
public final class Money implements Comparable<Money> {

  /** Scale of stored/booked amounts ({@code NUMERIC(14,2)}). */
  public static final int SCALE = 2;

  /** Scale of intermediate values ({@code NUMERIC(24,10)}), used for divisions (R-12). */
  public static final int INTERMEDIATE_SCALE = 10;

  /** Commercial rounding used everywhere (R-12). */
  public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

  /** Zero euros. */
  public static final Money ZERO = new Money(BigDecimal.ZERO);

  private final BigDecimal amount;

  private Money(BigDecimal amount) {
    this.amount = amount;
  }

  /**
   * Creates an amount from a {@link BigDecimal} without rounding.
   *
   * @param amount the amount in euros, not null
   * @return the money value
   */
  public static Money of(BigDecimal amount) {
    return new Money(Objects.requireNonNull(amount, "amount"));
  }

  /**
   * Creates an amount from a decimal string such as {@code "1234.56"} (dot as decimal separator).
   *
   * @param amount the amount in euros, not null
   * @return the money value
   * @throws NumberFormatException if the string is not a decimal number
   */
  public static Money of(String amount) {
    return of(new BigDecimal(Objects.requireNonNull(amount, "amount")));
  }

  /**
   * Creates an amount from whole cents.
   *
   * @param cents the amount in cents
   * @return the money value, e.g. {@code ofCents(12345)} = 123.45 €
   */
  public static Money ofCents(long cents) {
    return new Money(BigDecimal.valueOf(cents, SCALE));
  }

  /**
   * Sums the given amounts without rounding.
   *
   * @param amounts the amounts, may be empty but must not contain null
   * @return the sum, {@link #ZERO} for no amounts
   */
  public static Money sum(Iterable<Money> amounts) {
    BigDecimal total = BigDecimal.ZERO;
    for (Money money : amounts) {
      total = total.add(money.amount);
    }
    return new Money(total);
  }

  /**
   * Returns the unrounded amount.
   *
   * @return the amount in euros
   */
  public BigDecimal amount() {
    return amount;
  }

  /**
   * Adds another amount.
   *
   * @param other the amount to add
   * @return this + other, unrounded
   */
  public Money plus(Money other) {
    return new Money(amount.add(other.amount));
  }

  /**
   * Subtracts another amount.
   *
   * @param other the amount to subtract
   * @return this − other, unrounded
   */
  public Money minus(Money other) {
    return new Money(amount.subtract(other.amount));
  }

  /**
   * Multiplies by a factor (e.g. a share or a day ratio) without rounding.
   *
   * @param factor the factor
   * @return this × factor
   */
  public Money times(BigDecimal factor) {
    return new Money(amount.multiply(factor));
  }

  /**
   * Multiplies by a whole number.
   *
   * @param factor the factor
   * @return this × factor
   */
  public Money times(long factor) {
    return times(BigDecimal.valueOf(factor));
  }

  /**
   * Divides by a divisor with {@link #INTERMEDIATE_SCALE} decimal places (R-12), e.g. a monthly
   * amount divided by the days of the month (R-10).
   *
   * @param divisor the divisor, not zero
   * @return this ÷ divisor with 10 decimal places, HALF_UP
   * @throws ArithmeticException if the divisor is zero
   */
  public Money dividedBy(BigDecimal divisor) {
    return new Money(amount.divide(divisor, INTERMEDIATE_SCALE, ROUNDING));
  }

  /**
   * Divides by a whole number with {@link #INTERMEDIATE_SCALE} decimal places (R-12).
   *
   * @param divisor the divisor, not zero
   * @return this ÷ divisor with 10 decimal places, HALF_UP
   * @throws ArithmeticException if the divisor is zero
   */
  public Money dividedBy(long divisor) {
    return dividedBy(BigDecimal.valueOf(divisor));
  }

  /**
   * Returns the negated amount.
   *
   * @return −this
   */
  public Money negate() {
    return new Money(amount.negate());
  }

  /**
   * Returns the absolute amount.
   *
   * @return |this|
   */
  public Money abs() {
    return amount.signum() < 0 ? negate() : this;
  }

  /**
   * Rounds commercially to cents (R-12). Use only for output and booking, never for intermediate
   * results.
   *
   * @return the amount with scale 2, HALF_UP
   */
  public Money rounded() {
    return new Money(amount.setScale(SCALE, ROUNDING));
  }

  /**
   * Returns whether the amount is zero.
   *
   * @return true for 0 €
   */
  public boolean isZero() {
    return amount.signum() == 0;
  }

  /**
   * Returns whether the amount is greater than zero.
   *
   * @return true for amounts &gt; 0 €
   */
  public boolean isPositive() {
    return amount.signum() > 0;
  }

  /**
   * Returns whether the amount is less than zero.
   *
   * @return true for amounts &lt; 0 €
   */
  public boolean isNegative() {
    return amount.signum() < 0;
  }

  /**
   * Compares numerically with another amount.
   *
   * @param other the amount to compare with
   * @return true if this &gt; other
   */
  public boolean isGreaterThan(Money other) {
    return compareTo(other) > 0;
  }

  /**
   * Compares numerically with another amount.
   *
   * @param other the amount to compare with
   * @return true if this &lt; other
   */
  public boolean isLessThan(Money other) {
    return compareTo(other) < 0;
  }

  /**
   * Formats the rounded amount for the German UI and letters, e.g. {@code "1.234,56 €"} or {@code
   * "-0,50 €"}.
   *
   * @return the formatted amount
   */
  public String format() {
    DecimalFormat format =
        new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    format.setRoundingMode(ROUNDING);
    return format.format(rounded().amount()) + " €";
  }

  @Override
  public int compareTo(Money other) {
    return amount.compareTo(other.amount);
  }

  @Override
  public boolean equals(Object obj) {
    return obj instanceof Money other && amount.compareTo(other.amount) == 0;
  }

  @Override
  public int hashCode() {
    return amount.signum() == 0 ? 0 : amount.stripTrailingZeros().hashCode();
  }

  /** Returns the unrounded amount as a plain decimal string, e.g. {@code "1234.5"}. */
  @Override
  public String toString() {
    return amount.toPlainString();
  }
}

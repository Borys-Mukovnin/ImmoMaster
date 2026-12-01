package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MasterdataSummariesTest {

  private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
  private static final LocalDate MAR_31 = LocalDate.of(2026, 3, 31);

  @Test
  @DisplayName("F-02: a block covers its first and last day, open-ended blocks never end")
  void blockCoversInclusiveBounds() {
    UnitBlockSummary block = new UnitBlockSummary(DateRange.of(JAN_1, MAR_31), "Renovierung");
    assertThat(block.covers(JAN_1)).isTrue();
    assertThat(block.covers(MAR_31)).isTrue();
    assertThat(block.covers(JAN_1.minusDays(1))).isFalse();
    assertThat(block.covers(MAR_31.plusDays(1))).isFalse();

    UnitBlockSummary openEnded = new UnitBlockSummary(DateRange.from(JAN_1), "Wasserschaden");
    assertThat(openEnded.covers(LocalDate.of(2099, 12, 31))).isTrue();
  }

  @Test
  @DisplayName("F-16: a lease period overlaps a block on touching days and with open ends")
  void blockPeriodOverlapsLeasePeriod() {
    DateRange block = new UnitBlockSummary(DateRange.of(JAN_1, MAR_31), "Renovierung").period();
    assertThat(block.overlaps(DateRange.from(MAR_31))).isTrue();
    assertThat(block.overlaps(DateRange.from(MAR_31.plusDays(1)))).isFalse();
    assertThat(block.overlaps(DateRange.of(LocalDate.of(2025, 1, 1), JAN_1.minusDays(1))))
        .isFalse();
  }

  @Test
  @DisplayName("F-02: rentable from/until bound the rentable days; blocks are separate")
  void rentablePeriodAndBlocks() {
    RentalUnitSummary unit =
        unit(JAN_1, MAR_31, List.of(new UnitBlockSummary(DateRange.of(MAR_31, MAR_31), "Abnahme")));
    assertThat(unit.isRentableOn(JAN_1)).isTrue();
    assertThat(unit.isRentableOn(JAN_1.minusDays(1))).isFalse();
    assertThat(unit.isRentableOn(MAR_31.plusDays(1))).isFalse();
    assertThat(unit.isBlockedOn(MAR_31)).isTrue();
    assertThat(unit.isBlockedOn(JAN_1)).isFalse();

    RentalUnitSummary unrestricted = unit(null, null, List.of());
    assertThat(unrestricted.isRentableOn(LocalDate.of(1990, 1, 1))).isTrue();
    assertThat(unrestricted.isBlockedOn(JAN_1)).isFalse();
  }

  @Test
  @DisplayName("F-04: address lines skip missing parts")
  void addressLines() {
    assertThat(new Address("Fachinformatikerstraße", "31", "42651", "Solingen").lines())
        .containsExactly("Fachinformatikerstraße 31", "42651 Solingen");
    assertThat(new Address(null, null, "42651", "Solingen").lines())
        .containsExactly("42651 Solingen");
    assertThat(new Address(null, " ", null, null).lines()).isEmpty();
  }

  private static RentalUnitSummary unit(
      LocalDate rentableFrom, LocalDate rentableUntil, List<UnitBlockSummary> blocks) {
    return new RentalUnitSummary(
        1L,
        1L,
        "EG_L",
        UnitType.APARTMENT,
        "EG links",
        new BigDecimal("58.00"),
        rentableFrom,
        rentableUntil,
        blocks);
  }
}

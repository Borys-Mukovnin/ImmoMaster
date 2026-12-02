package de.immomaster.reporting.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.web.ArrearsView.Page;
import de.immomaster.reporting.web.ArrearsView.Sort;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArrearsViewTest {

  @Test
  @DisplayName("F-61: page numbers outside the list show the first or last page")
  void pageBounds() {
    List<ArrearsEntry> entries =
        IntStream.rangeClosed(1, 26).mapToObj(ArrearsViewTest::entry).toList();

    assertThat(ArrearsView.page(entries, 0).page()).isEqualTo(1);
    Page last = ArrearsView.page(entries, 99);
    assertThat(last.page()).isEqualTo(2);
    assertThat(last.rows()).hasSize(1);
    assertThat(last.hasNext()).isFalse();
    assertThat(last.hasPrevious()).isTrue();
    assertThat(ArrearsView.page(List.of(), 3))
        .extracting(Page::page, Page::totalPages, Page::totalRows)
        .containsExactly(1, 1, 0);
  }

  @Test
  @DisplayName("F-61: unknown sort parameters sort by level; equal values keep the service order")
  void sortParsingAndStability() {
    assertThat(Sort.parse(null)).isEqualTo(Sort.LEVEL);
    assertThat(Sort.parse("nonsense")).isEqualTo(Sort.LEVEL);
    assertThat(Sort.parse(" Amount ")).isEqualTo(Sort.AMOUNT);

    List<ArrearsEntry> entries = List.of(entry(1), entry(2), entry(3));
    assertThat(ArrearsView.filterAndSort(entries, null, Sort.AMOUNT, true))
        .extracting(ArrearsEntry::leaseId)
        .containsExactly(1L, 2L, 3L);
  }

  private static ArrearsEntry entry(int i) {
    return new ArrearsEntry(
        i,
        "V-" + i,
        1,
        "Partei" + i,
        "U" + i,
        Money.of("100.00"),
        LocalDate.of(2026, 1, 5),
        AlertLevel.INFO);
  }
}

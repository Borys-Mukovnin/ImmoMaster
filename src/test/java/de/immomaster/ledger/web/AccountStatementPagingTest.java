package de.immomaster.ledger.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.ledger.web.AccountStatementView.Journal;
import de.immomaster.ledger.web.AccountStatementView.JournalRow;
import de.immomaster.ledger.web.AccountStatementView.Side;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** F-23, spec 3.5: the journal shows 25 bookings per page, pages start at 0. */
class AccountStatementPagingTest {

  private static final LocalDate DAY = LocalDate.of(2025, 10, 1);
  private static final List<JournalRow> ROWS =
      IntStream.rangeClosed(1, 26)
          .mapToObj(i ->
              new JournalRow(
                  DAY, "B" + i, "", "Soll", "", Money.of("1"), Money.ZERO, Money.of("-" + i)))
          .toList();

  @Test
  @DisplayName("3.5: 26 bookings fill one page and one row; sums and CSV rows cover all pages")
  void pages() {
    assertThat(page(0).rows()).hasSize(25);
    assertThat(page(1).rows()).extracting(AccountStatementView.Line::text).containsExactly("B26");
    assertThat(page(2).rows()).isEmpty();
    assertThat(page(-1)).isEqualTo(page(0));
    for (int i = 0; i < 3; i++) {
      assertThat(page(i).matching()).hasSize(26);
      assertThat(page(i).sumDebit()).isEqualTo("26,00 €");
      assertThat(page(i).closing()).isEqualTo("−26,00 €");
    }
  }

  private static Journal page(int page) {
    return AccountStatementView.filter(ROWS, DAY, DAY, Side.ALL, null, page);
  }
}

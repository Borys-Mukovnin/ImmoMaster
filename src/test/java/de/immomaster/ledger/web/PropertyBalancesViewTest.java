package de.immomaster.ledger.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.internal.PropertyBalanceRow;
import de.immomaster.ledger.web.PropertyBalancesView.Sort;
import de.immomaster.ledger.web.PropertyBalancesView.State;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** F-23, spec 3.5: paging, sorting and CSV cells of the balances list. */
class PropertyBalancesViewTest {

  private static final LocalDate DATE = LocalDate.of(2025, 10, 31);

  @Test
  @DisplayName("3.5: 25 leases per page; the sums cover all pages")
  void paging() {
    List<PropertyBalanceRow> rows =
        IntStream.rangeClosed(1, 26).mapToObj(i -> row(i, "Mieter" + i, "10")).toList();

    assertThat(PropertyBalancesView.page(rows, 0)).hasSize(25);
    assertThat(PropertyBalancesView.page(rows, 1))
        .extracting(PropertyBalancesView.Row::tenants)
        .containsExactly("Mieter26");
    assertThat(PropertyBalancesView.page(rows, Integer.MAX_VALUE)).isEmpty();
    assertThat(PropertyBalancesView.Totals.of(rows).due()).isEqualTo(Money.of("260"));
  }

  @Test
  @DisplayName("3.5: names sort the German way, ties by lease number in both directions")
  void germanOrder() {
    List<PropertyBalanceRow> rows =
        List.of(row(1, "Zander", "10"), row(2, "Özil", "10"), row(3, "Otto", "20"));

    assertThat(PropertyBalancesView.filterAndSort(rows, State.ALL, null, Sort.TENANT, true))
        .extracting(r -> r.partyNames().getFirst())
        .containsExactly("Otto", "Özil", "Zander");
    assertThat(PropertyBalancesView.filterAndSort(rows, State.ALL, " ", Sort.DUE, false))
        .extracting(r -> r.lease().leaseNumber())
        .containsExactly("V-3", "V-1", "V-2");
    assertThat(PropertyBalancesView.filterAndSort(rows.reversed(), State.ALL, "", Sort.DUE, true))
        .extracting(r -> r.lease().leaseNumber())
        .containsExactly("V-1", "V-2", "V-3");
  }

  @Test
  @DisplayName("F-23: names that look like formulas are neutralised in the CSV")
  void csvInjection() {
    assertThat(PropertyBalancesView.csv(List.of(row(1, "=1+1", "10")), "Haus", DATE))
        .contains("\"'=1+1\"");
  }

  private static PropertyBalanceRow row(int id, String tenant, String due) {
    return new PropertyBalanceRow(
        new LeaseSummary(
            id, "V-" + id, LeaseType.RESIDENTIAL, 1L, LocalDate.of(2025, 1, 1), null, false),
        List.of(tenant),
        List.of("U" + id),
        new LeaseBalance(id, DATE, Money.of(due), Money.ZERO, Money.of(due)));
  }
}

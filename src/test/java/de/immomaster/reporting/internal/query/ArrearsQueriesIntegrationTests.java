package de.immomaster.reporting.internal.query;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.reporting.internal.query.ArrearsQueries.LeaseLabel;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-61: labels of the arrears list against {@code reporting/arrears-labels.sql}. Each test runs in
 * a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/arrears-labels.sql")
class ArrearsQueriesIntegrationTests {

  private static final LocalDate REFERENCE_DATE = LocalDate.of(2025, 12, 10);

  @Autowired ArrearsQueries queries;

  @Test
  @DisplayName(
      "F-61: a lease is labelled with its main tenants and units on the reference date or its"
          + " last day; the last ones if none is left then")
  void leaseLabels() {
    Map<Long, LeaseLabel> labels =
        queries.leaseLabels(List.of(9831L, 9832L, 9833L, 9899L), REFERENCE_DATE);

    assertThat(labels)
        .containsOnlyKeys(9831L, 9832L, 9833L)
        .containsEntry(9831L, new LeaseLabel(9831, "V-R-1", null, "Carl Neu", "R1, RSP1"))
        .containsEntry(
            9832L,
            new LeaseLabel(
                9832,
                "V-R-2",
                LocalDate.of(2025, 10, 31),
                "Erbengemeinschaft Berg, Emil Ende",
                "R2"))
        .containsEntry(
            9833L, new LeaseLabel(9833, "V-R-3", LocalDate.of(2025, 12, 31), "Emil Ende", "R3"));
  }

  @Test
  @DisplayName("F-61: without a main tenant on the day the co-tenant is named")
  void coTenantWithoutMainTenant() {
    assertThat(queries.leaseLabels(List.of(9834L), REFERENCE_DATE))
        .containsEntry(9834L, new LeaseLabel(9834, "V-R-4", null, "Dora Mit", ""));
  }

  @Test
  @DisplayName("F-61: no leases, no query")
  void noLeases() {
    assertThat(queries.leaseLabels(List.of(), REFERENCE_DATE)).isEmpty();
  }

  @Test
  @DisplayName("F-61: all active properties without a filter; a chosen one even if deactivated")
  void propertyIds() {
    assertThat(queries.propertyIds(null)).contains(9801L, 9802L).doesNotContain(9803L);
    assertThat(queries.propertyIds(9803L)).containsExactly(9803L);
  }
}

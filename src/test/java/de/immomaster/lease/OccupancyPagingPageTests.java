package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sorting and 25 rows per page of the occupancy overview (F-03, spec 3.5) on the 30 units of {@code
 * lease/occupancy-paging.sql}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/occupancy-paging.sql")
class OccupancyPagingPageTests {

  private static final String URL = "/properties/4901/occupancy?referenceDate=2026-03-01";
  private static final Pattern UNIT_CODE = Pattern.compile(">P_(\\d{2})<");
  private static final Pattern PAGINATION =
      Pattern.compile("(?s)<nav class=\"app-pagination\".*?</nav>");

  @Autowired MockMvc mvc;

  @Test
  @DisplayName("F-03, 3.5: 25 rows per page; the counts line still covers all units")
  void paging() throws Exception {
    String first = page(URL);
    assertThat(codes(first)).hasSize(25).startsWith("P_01").endsWith("P_25");
    assertThat(first).contains("Zeige 1–25 von 30", "30 Einheiten", "Seite 1 von 2", "25 je Seite");

    String second = page(URL + "&page=1");
    assertThat(codes(second)).containsExactly("P_26", "P_27", "P_28", "P_29", "P_30");
    assertThat(second).contains("Zeige 26–30 von 30", "30 Einheiten");
  }

  @Test
  @DisplayName("F-03, 3.5: a page after the last one shows a hint and a way back")
  void pageAfterLast() throws Exception {
    String html = page(URL + "&page=9");
    assertThat(codes(html)).isEmpty();
    assertThat(html).contains("Keine Einträge auf dieser Seite, 30 insgesamt", "page=1");
  }

  @Test
  @DisplayName(
      "F-03, 3.5: sorting by unit code and living area, both directions, no-area units last")
  void sortByCodeAndArea() throws Exception {
    assertThat(codes(page(URL + "&sort=code&dir=asc")).getFirst()).isEqualTo("P_01");
    assertThat(codes(page(URL + "&sort=code&dir=desc")).getFirst()).isEqualTo("P_30");
    assertThat(codes(page(URL + "&sort=area&dir=asc")).getFirst()).isEqualTo("P_01");
    assertThat(codes(page(URL + "&sort=area&dir=desc")).getFirst()).isEqualTo("P_29");
    assertThat(codes(page(URL + "&sort=area&dir=desc&page=1")))
        .containsExactly("P_02", "P_01", "P_10", "P_20", "P_30");
  }

  @Test
  @DisplayName("F-03, 3.5: sorting by type, status and tenant name")
  void sortByTypeStatusAndTenant() throws Exception {
    assertThat(codes(page(URL + "&sort=type&dir=asc")).getFirst()).isEqualTo("P_01");
    assertThat(codes(page(URL + "&sort=type&dir=desc")).getFirst()).isEqualTo("P_10");

    assertThat(codes(page(URL + "&sort=status&dir=asc")).subList(0, 5))
        .containsExactly("P_07", "P_14", "P_21", "P_28", "P_03");
    assertThat(codes(page(URL + "&sort=status&dir=desc&page=1")))
        .containsExactly("P_03", "P_07", "P_14", "P_21", "P_28");

    assertThat(codes(page(URL + "&sort=tenant&dir=asc")).getFirst()).isEqualTo("P_01");
    assertThat(codes(page(URL + "&sort=tenant&dir=desc")).getFirst()).isEqualTo("P_29");
    // Units without a tenant stay last, like units without a living area.
    assertThat(codes(page(URL + "&sort=tenant&dir=asc&page=1")))
        .containsExactly("P_07", "P_14", "P_21", "P_28", "P_30");
  }

  @Test
  @DisplayName("F-03, 3.5: filters, search and paging combine and the pager keeps them")
  void filtersAndPaging() throws Exception {
    String apartments = page(URL + "&type=APARTMENT&sort=code&dir=desc");
    assertThat(codes(apartments)).hasSize(25).startsWith("P_29");
    assertThat(pagination(apartments))
        .contains("referenceDate=2026-03-01", "type=APARTMENT", "sort=code", "dir=desc", "page=1");
    assertThat(apartments).contains("name=\"sort\" value=\"code\"", "name=\"dir\" value=\"desc\"");
    assertThat(codes(page(URL + "&type=APARTMENT&sort=code&dir=desc&page=1")))
        .containsExactly("P_02", "P_01");

    String vacant = page(URL + "&status=VACANT");
    assertThat(codes(vacant)).containsExactly("P_07", "P_14", "P_21", "P_28");
    assertThat(vacant).contains("Zeige 1–4 von 4");

    assertThat(codes(page(URL + "&q=P_19"))).containsExactly("P_19");
  }

  @Test
  @DisplayName("F-03, 3.5: changing a filter keeps the chosen sort order")
  void orderSurvivesFilterChange() throws Exception {
    // P_07 matches the search but has no tenant, so it stays last; the rented units follow the
    // chosen tenant order, not the filter order.
    assertThat(codes(page(URL + "&type=APARTMENT&q=P_0&sort=tenant&dir=desc")))
        .containsExactly("P_09", "P_08", "P_06", "P_05", "P_04", "P_03", "P_02", "P_01", "P_07");
  }

  @Test
  @DisplayName("F-03, 3.5: an unknown sort or direction falls back to unit code ascending")
  void unknownSortFallsBack() throws Exception {
    assertThat(codes(page(URL + "&sort=nonsense&dir=sideways")).getFirst()).isEqualTo("P_01");
  }

  private String page(String url) throws Exception {
    return mvc.perform(get(url).with(user("u").roles("MANAGEMENT")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /** The unit codes of the rendered rows, in the order of the page. */
  private static List<String> codes(String html) {
    Matcher matcher = UNIT_CODE.matcher(html);
    return matcher.results().map(m -> "P_" + m.group(1)).toList();
  }

  /** The pagination nav of the page, or an empty string if it is missing. */
  private static String pagination(String html) {
    Matcher matcher = PAGINATION.matcher(html);
    return matcher.find() ? matcher.group() : "";
  }
}

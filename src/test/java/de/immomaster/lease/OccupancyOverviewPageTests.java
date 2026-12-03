package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Occupancy overview (F-03, E-10) on the data of {@code lease/occupancy-overview.sql}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/occupancy-overview.sql")
class OccupancyOverviewPageTests {

  private static final long PROPERTY = 8701;
  private static final LocalDate REF = LocalDate.of(2026, 3, 1);
  private static final String URL = "/properties/8701/occupancy?referenceDate=2026-03-01";

  @Autowired MockMvc mvc;
  @Autowired OccupancyOverviewService overview;

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-03, E-10: status per unit at the reference date; drafts don't count")
  void statuses() {
    assertThat(overview.overview(PROPERTY, REF))
        .extracting(UnitOccupancy::code, UnitOccupancy::status)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("A_RENT", UnitStatus.RENTED),
            org.assertj.core.groups.Tuple.tuple("B_TERM", UnitStatus.TERMINATED),
            org.assertj.core.groups.Tuple.tuple("C_FREE", UnitStatus.VACANT),
            org.assertj.core.groups.Tuple.tuple("D_BLOCK", UnitStatus.BLOCKED),
            org.assertj.core.groups.Tuple.tuple("E_DRAFT", UnitStatus.VACANT),
            org.assertj.core.groups.Tuple.tuple("G_1", UnitStatus.VACANT));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-03: tenants and lease history come from lease and masterdata")
  void tenantsAndHistory() {
    List<UnitOccupancy> rows = overview.overview(PROPERTY, REF);
    assertThat(rows.getFirst().current().getFirst().tenants()).containsExactly("Anna Muster");
    UnitOccupancy free = rows.get(2);
    assertThat(free.current()).isEmpty();
    assertThat(free.history())
        .singleElement()
        .satisfies(h -> {
          assertThat(h.leaseNumber()).isEqualTo("V-OV-0");
          assertThat(h.tenants()).containsExactly("Carla Früher");
        });
    assertThat(overview.overview(-1, REF)).isEmpty();
  }

  @Test
  @DisplayName("F-03: the overview service requires a login")
  void serviceRequiresLogin() {
    assertThatThrownBy(() -> overview.overview(PROPERTY, REF))
        .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
  }

  @Test
  @DisplayName("F-03: the page is readable by all three roles and requires a login")
  void readableByAllRoles() throws Exception {
    for (String role : List.of("ADMIN", "CLERK", "MANAGEMENT")) {
      mvc.perform(get(URL).with(user("u").roles(role))).andExpect(status().isOk());
      mvc.perform(get("/leases").with(user("u").roles(role)))
          .andExpect(status().isOk())
          .andExpect(
              content().string(org.hamcrest.Matchers.containsString("/properties/8701/occupancy")));
    }
    mvc.perform(get(URL)).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
    mvc.perform(get("/properties/999999/occupancy").with(user("u").roles("CLERK")))
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("F-03: the page shows German status labels, the block reason and the history")
  void pageContent() throws Exception {
    String html =
        mvc.perform(get(URL).with(user("u").roles("CLERK")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(html)
        .contains(
            "Stichtag 01.03.2026", "6 Einheiten · 1 vermietet · 1 gekündigt · 3 frei · 1 gesperrt")
        .contains("Anna Muster", "V-OV-1", "30.06.2026", "Wasserschaden", "Vertragshistorie (1)")
        .contains("01.01.2023 – 31.12.2025", "58,5 m²");
  }

  @Test
  @DisplayName("F-03: filters by type and status and searches by unit code or tenant")
  void filtersAndSearch() throws Exception {
    assertThat(page(URL + "&status=VACANT"))
        .contains("C_FREE", "E_DRAFT", "G_1")
        .doesNotContain("A_RENT");
    assertThat(page(URL + "&type=GARAGE")).contains("G_1").doesNotContain("C_FREE");
    assertThat(page(URL + "&q=muster")).contains("A_RENT").doesNotContain("B_TERM", "G_1");
    assertThat(page(URL + "&q=d_blo")).contains("D_BLOCK").doesNotContain("A_RENT");
    assertThat(page(URL + "&status=NONSENSE")).contains("A_RENT", "G_1");
    assertThat(page(URL + "&status=RENTED&q=xyz")).contains("Keine Einheiten für diese Auswahl.");
  }

  private String page(String url) throws Exception {
    return mvc.perform(get(url).with(user("u").roles("MANAGEMENT")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }
}

package de.immomaster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** 3.5, figure 7: the header shows the property selector and the global search on every page. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class HeaderLayoutTests {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  private long property;

  @BeforeEach
  void setUp() {
    property =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Kopfhaus 31', 'Teststraße', '1', '42651', 'Solingen') RETURNING id",
            Long.class);
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("x").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ADMIN", "CLERK", "MANAGEMENT"})
  @DisplayName("3.5: every page's header has the property selector and the search field")
  void showsSelectorAndSearch(String role) throws Exception {
    assertThat(page("/dashboard", role))
        .contains("action=\"/properties/select\"", "Alle Liegenschaften")
        .contains("<option value=\"" + property + "\">Kopfhaus 31, Solingen</option>")
        .contains("action=\"/search\"", "placeholder=\"Suche: Person, Vertrag, Einheit …\"");
  }

  @Test
  @DisplayName("3.5: on a property's page the selector shows that property")
  void preselects() throws Exception {
    assertThat(page("/properties/" + property, "CLERK"))
        .contains(
            "<option value=\""
                + property
                + "\" selected=\"selected\">Kopfhaus 31, Solingen</option>");
  }

  @Test
  @DisplayName("3.5: the login page has no selector and no search")
  void notOnLogin() throws Exception {
    String html =
        mvc.perform(get("/login"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(html).doesNotContain("/properties/select", "action=\"/search\"");
  }
}

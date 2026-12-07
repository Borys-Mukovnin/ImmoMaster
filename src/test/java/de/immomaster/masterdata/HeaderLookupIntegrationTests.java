package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.util.List;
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

/**
 * 3.5 (header, figure 7): what masterdata provides for the property selector and the global search.
 * Each test is rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class HeaderLookupIntegrationTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired RentalUnitService units;
  @Autowired MockMvc mvc;

  private long solingen;
  private long wuppertal;
  private long inactive;

  @BeforeEach
  void setUp() {
    solingen = property("Kopfzeilenstraße 31", "Solingen", true);
    wuppertal = property("Kopfzeilenweg 2", "Wuppertal", true);
    inactive = property("Kopfzeilen-Altbau", "Hagen", false);
    unit(solingen, "QXH_EG_L");
    unit(solingen, "QXH_OG1_R");
    unit(wuppertal, "qxh_eg_l");
    unit(wuppertal, "QX%_W1");
  }

  private long property(String name, String city, boolean active) {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city, active)"
            + " VALUES (?, 'Teststraße', '1', '42651', ?, ?) RETURNING id",
        Long.class,
        name,
        city,
        active);
  }

  private void unit(long propertyId, String code) {
    jdbc.update(
        "INSERT INTO rental_unit (property_id, code, unit_type) VALUES (?, ?, 'GARAGE')",
        propertyId,
        code);
  }

  @Test
  @DisplayName("3.5: unit codes are found in all properties, ignoring case, by part of the code")
  void searchesUnitCodes() {
    List<RentalUnitSummary> found = units.searchByCode("  qxh_eg  ", 10);

    assertThat(found)
        .extracting(RentalUnitSummary::code, RentalUnitSummary::propertyId)
        .containsExactlyInAnyOrder(tuple("QXH_EG_L", solingen), tuple("qxh_eg_l", wuppertal));
    assertThat(units.searchByCode("OG1", 10))
        .extracting(RentalUnitSummary::code)
        .contains("QXH_OG1_R")
        .doesNotContain("QXH_EG_L");
  }

  @Test
  @DisplayName("3.5: the search treats % and _ as text and handles blank queries and limits")
  void searchEdgeCases() {
    assertThat(units.searchByCode("QX%", 10))
        .extracting(RentalUnitSummary::code)
        .containsExactly("QX%_W1");
    assertThat(units.searchByCode("QXH_", 10)).hasSize(3);
    assertThat(units.searchByCode("QXH", 1)).hasSize(1);
    assertThat(units.searchByCode("   ", 10)).isEmpty();
    assertThat(units.searchByCode(null, 10)).isEmpty();
    assertThat(units.searchByCode("QXH", 0)).isEmpty();
    assertThat(units.searchByCode("gibt-es-nicht", 10)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ADMIN", "CLERK", "MANAGEMENT"})
  @DisplayName("3.5: every page has the active properties for the header, with name and city")
  @SuppressWarnings("unchecked")
  void headerProperties(String role) throws Exception {
    List<Object> properties =
        (List<Object>)
            mvc.perform(get("/persons").with(user("x").roles(role)))
                .andExpect(status().isOk())
                .andExpect(model().attribute("layoutPropertyId", (Object) null))
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("layoutProperties");

    assertThat(properties)
        .extracting("id", "label")
        .contains(
            tuple(solingen, "Kopfzeilenstraße 31, Solingen"),
            tuple(wuppertal, "Kopfzeilenweg 2, Wuppertal"));
    assertThat(properties).extracting("id").doesNotContain(inactive);
  }

  @Test
  @DisplayName("3.5: on a property's page the selector is preselected")
  void preselectsProperty() throws Exception {
    mvc.perform(get("/properties/" + solingen).with(user("x").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(model().attribute("layoutPropertyId", solingen));
  }

  @Test
  @DisplayName("3.5: on an inactive property's page the selector still shows that property")
  @SuppressWarnings("unchecked")
  void showsInactiveCurrentProperty() throws Exception {
    List<Object> properties =
        (List<Object>)
            mvc.perform(get("/properties/" + inactive).with(user("x").roles("CLERK")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("layoutPropertyId", inactive))
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("layoutProperties");

    assertThat(properties).extracting("id").contains(inactive, solingen);
  }

  @Test
  @DisplayName("3.5: choosing a property leads to its occupancy, 'Alle' to the list")
  void selectRedirects() throws Exception {
    mvc.perform(
            get("/properties/select")
                .param("propertyId", Long.toString(wuppertal))
                .with(user("x").roles("MANAGEMENT")))
        .andExpect(redirectedUrl("/properties/" + wuppertal + "/occupancy"));
    mvc.perform(
            get("/properties/select").param("propertyId", "").with(user("x").roles("MANAGEMENT")))
        .andExpect(redirectedUrl("/properties"));
    mvc.perform(
            get("/properties/select")
                .param("propertyId", "abc")
                .with(user("x").roles("MANAGEMENT")))
        .andExpect(redirectedUrl("/properties"));
  }
}

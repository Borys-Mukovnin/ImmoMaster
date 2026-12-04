package de.immomaster.costs.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.FuelEntryService;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-33 to F-36: page "Heizung &amp; Verbrauch" on {@code consumption-readings.sql} (property 8801,
 * 260 m²) with the fuel data of T-06. Each test is rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/costs/consumption-readings.sql")
class HeatingPageTests {

  private static final String PAGE = "/costs/heating";
  private static final String PAGE_2025 = PAGE + "?propertyId=8801&year=2025";

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  @MockitoSpyBean FuelEntryService fuelEntries;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    jdbc.update(
        "INSERT INTO fuel_stock_reading (property_id, reading_date, quantity, stock_value, capacity)"
            + " VALUES (8801, '2024-12-31', 9441, 2862.23, 20000), (8801, '2025-12-31', 11065, NULL,"
            + " NULL)");
    jdbc.update(
        "INSERT INTO fuel_delivery (property_id, delivery_date, supplier, quantity, unit, amount)"
            + " VALUES (8801, '2025-03-10', 'Pellets GmbH', 8800, 'kg', 2587.20)");
  }

  @Test
  @DisplayName("F-33, T-06: deliveries, readings, consumption and FIFO values in German format")
  void fuel() throws Exception {
    assertThat(html(get(PAGE_2025), "MANAGEMENT"))
        .containsSubsequence("= Verbrauch und Brennstoffkosten", "7.176 kg", "2.175,55 €")
        .containsSubsequence("Endbestand 31.12.", "11.065 kg", "3.273,88 €")
        .containsSubsequence("10.03.2025", "Pellets GmbH", "8.800 kg", "2.587,20 €")
        .containsSubsequence("31.12.2024", "9.441 kg", "20.000 kg", "2.862,23 €");
  }

  @Test
  @DisplayName("F-34: heating costs with base and consumption part and the share of the property")
  void heatingCosts() throws Exception {
    jdbc.update(
        "UPDATE property SET heating_consumption_share = 60, base_cost_allocation_key = 'NHN'"
            + " WHERE id = 8801");

    assertThat(html(get(PAGE_2025), "CLERK"))
        .containsSubsequence("= Heizkosten H", "2.175,55 €")
        .containsSubsequence("Grundkosten, verteilt nach Wohnfläche (NHN)", "40 %", "870,22 €")
        .containsSubsequence("Verbrauchskosten", "60 %", "1.305,33 €")
        .contains("href=\"/properties/8801\"");
    jdbc.update("UPDATE property SET base_cost_allocation_key = 'AGT' WHERE id = 8801");
    em.clear();
    assertThat(html(get(PAGE_2025), "CLERK"))
        .contains("Grundkosten, verteilt nach Wohnfläche und Gradtagen (AGT)");
  }

  @Test
  @DisplayName("F-33, F-34: missing fuel data is named instead of an error page")
  void incompleteFuel() throws Exception {
    jdbc.update("DELETE FROM fuel_stock_reading WHERE reading_date = '2025-12-31'");

    assertThat(html(get(PAGE_2025), "CLERK"))
        .contains("Noch nicht berechenbar: Für den 31.12.2025 fehlt die Bestandsablesung")
        .doesNotContain("= Heizkosten H", "Heizkosten und ihre Aufteilung");
  }

  @Test
  @DisplayName("F-33: a delivery is added; the page then shows the year of the delivery")
  void addDelivery() throws Exception {
    mvc.perform(delivery("", "2025-11-01", "1.000,5", "500,00").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025))
        .andExpect(flash().attribute("success", "Lieferung gespeichert."));
    mvc.perform(delivery("", "2026-01-02", "10", "5").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE + "?propertyId=8801&year=2026"));
    mvc.perform(delivery("", "2024-12-31", "10", "5").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE + "?propertyId=8801&year=2024"));

    assertThat(html(get(PAGE_2025), "CLERK")).containsSubsequence("01.11.2025", "1.000,5 kg");
  }

  @Test
  @DisplayName("F-33: a delivery is edited and deleted with its version (F-85)")
  void editDelivery() throws Exception {
    long id = jdbc.queryForObject("SELECT max(id) FROM fuel_delivery", Long.class);
    assertThat(html(get(PAGE_2025 + "&delivery=" + id), "CLERK"))
        .contains("Lieferung bearbeiten", "value=\"2025-03-10\"", "value=\"8.800\"")
        .contains("value=\"2.587,20\"", "action=\"/costs/heating/deliveries/" + id + "\"");

    mvc.perform(
            delivery("/" + id, "2025-03-10", "8800", "2600")
                .param("version", "0")
                .with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
    em.flush();
    assertThat(html(delivery("/" + id, "2025-03-10", "8800", "1").param("version", "0"), "CLERK"))
        .contains("zwischenzeitlich von einem anderen Benutzer geändert")
        .contains("Aktuellen Stand neu laden");
    mvc.perform(
            write("/deliveries/" + id + "/delete")
                .param("version", "1")
                .with(user("c").roles("CLERK")))
        .andExpect(flash().attribute("success", "Lieferung gelöscht."));
  }

  @Test
  @DisplayName("F-33, BR-11: wrong input is marked in German and stays; rule errors are shown")
  void deliveryErrors() throws Exception {
    assertThat(html(delivery("", "2025-11-01", "viel", "12,3x"), "CLERK"))
        .contains("Bitte die markierten Eingaben prüfen.", "value=\"viel\"", "value=\"12,3x\"")
        .contains("Bitte eine Menge ab 0", "Bitte einen Betrag ab 0");
    assertThat(html(delivery("", "2025-11-01", "0.500", "1"), "CLERK"))
        .as("a decimal point is not read as thousands")
        .contains("Bitte eine Menge ab 0", "value=\"0.500\"");
  }

  @Test
  @DisplayName("F-33, BR-11: all empty required fields are marked at once")
  void requiredFields() throws Exception {
    assertThat(html(write("/deliveries"), "CLERK"))
        .contains("Bitte das Lieferdatum angeben.", "Bitte die Liefermenge angeben.")
        .contains("Bitte die Einheit angeben", "Bitte den Lieferbetrag angeben");
    assertThat(html(write("/readings"), "CLERK"))
        .contains("Bitte den Stichtag angeben.", "Bitte den Bestand angeben");
  }

  @Test
  @DisplayName("F-33: the same delivery sent twice is only recorded once")
  void sameDeliveryTwice() throws Exception {
    mvc.perform(delivery("", "2025-11-01", "1.000", "500").with(user("a").roles("ADMIN")))
        .andExpect(redirectedUrl(PAGE_2025));

    assertThat(html(delivery("", "2025-11-01", "1.000,0", "500,00"), "ADMIN"))
        .contains("Diese Lieferung ist schon erfasst");
    em.flush();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM fuel_delivery WHERE delivery_date = '2025-11-01'",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("F-33: a reading is added, edited and deleted; negative consumption is rejected")
  void readings() throws Exception {
    long id =
        jdbc.queryForObject(
            "SELECT id FROM fuel_stock_reading WHERE property_id = 8801"
                + " AND reading_date = '2025-12-31'",
            Long.class);
    assertThat(html(reading("", "2025-12-31", "1"), "CLERK")).contains("schon eine Ablesung");
    assertThat(html(reading("/" + id, "2025-12-31", "18.300").param("version", "0"), "CLERK"))
        .contains("negativer Verbrauch", "value=\"18.300\"", "Ablesung bearbeiten");
    assertThat(html(get(PAGE_2025 + "&reading=" + id), "CLERK"))
        .contains("Ablesung bearbeiten", "value=\"2025-12-31\"", "value=\"11.065\"");
    mvc.perform(
            reading("/" + id, "2025-12-31", "11.000")
                .param("capacity", "20.000")
                .param("determinationMethod", "Schätzung")
                .param("version", "0")
                .with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
    em.flush();
    assertThat(html(get(PAGE_2025), "MANAGEMENT"))
        .containsSubsequence("31.12.2025", "11.000 kg", "20.000 kg", "Schätzung");
    mvc.perform(
            write("/readings/" + id + "/delete")
                .param("version", "1")
                .with(user("c").roles("CLERK")))
        .andExpect(flash().attribute("success", "Bestandsablesung gelöscht."));
    mvc.perform(reading("", "2025-12-31", "11.065").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
  }

  @Test
  @DisplayName("F-35: CO2 costs are saved and shown with tier, landlord and tenant share")
  void co2() throws Exception {
    mvc.perform(co2("120", "6.500").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
    em.flush();

    // 6,500 kg / 260 m² = 25 kg per m² and year: 22 to below 27 → 30 % landlord (4th tier)
    assertThat(html(get(PAGE_2025), "MANAGEMENT"))
        .containsSubsequence("120,00 €", "25 kg CO2 je m² und Jahr")
        .containsPattern("<dt[^>]*>Stufe</dt>\\s*<dd[^>]*>4</dd>")
        .containsSubsequence("36,00 € (30 %)", "84,00 € (70 %)");
    assertThat(html(co2("", "x"), "CLERK"))
        .contains("Bitte den Betrag angeben, notfalls 0.", "Bitte eine Menge ab 0", "value=\"x\"");
    assertThat(html(co2("1", "1"), "CLERK"))
        .contains("bereits CO2-Kosten erfasst", "Aktuellen Stand neu laden");
  }

  @Test
  @DisplayName("F-35, F-85: CO2 costs are corrected with their version, a stale one is rejected")
  void correctCo2() throws Exception {
    mvc.perform(co2("120", "6.500").with(user("c").roles("CLERK")));
    em.flush();
    mvc.perform(co2("130", "6.500").param("version", "0").with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
    em.flush();

    assertThat(html(co2("140", "6.500").param("version", "0"), "CLERK"))
        .contains("zwischenzeitlich von einem anderen Benutzer geändert");
    assertThat(html(get(PAGE_2025), "MANAGEMENT")).contains("130,00 €");
  }

  @Test
  @DisplayName("F-35, R-09: the shown emissions never reach the limit of the next tier")
  void co2JustBelowTheNextTier() throws Exception {
    // 7,019 kg / 260 m² = 26.996...: still the 4th tier (22 to below 27)
    mvc.perform(co2("120", "7.019").with(user("c").roles("CLERK")));
    em.flush();

    assertThat(html(get(PAGE_2025), "CLERK"))
        .contains("26,99 kg CO2 je m² und Jahr")
        .containsPattern("<dt[^>]*>Stufe</dt>\\s*<dd[^>]*>4</dd>");
  }

  @Test
  @DisplayName("F-35, E-07: pellets show 0.00 €")
  void pellets() throws Exception {
    jdbc.update("UPDATE property SET fuel_type = 'Pellets' WHERE id = 8801");

    assertThat(html(get(PAGE_2025), "CLERK"))
        .containsPattern("<dt[^>]*>CO2-Kosten</dt><dd[^>]*>0,00 €</dd>")
        .doesNotContain(">Stufe<");
    mvc.perform(co2("10", "0").with(user("c").roles("CLERK")));
    em.flush();
    assertThat(html(get(PAGE_2025), "CLERK"))
        .contains("Für Holzbrennstoffe fallen keine CO2-Kosten an.");
  }

  @Test
  @DisplayName("F-36: one input per lease unit and vacancy, saved in one submit")
  void consumption() throws Exception {
    String page = html(get(PAGE_2025), "CLERK");
    assertThat(page)
        .containsSubsequence("W_1", "Vertrag V-CR-1", "W_2", "Vertrag V-CR-2", "Leerstand")
        .contains("name=\"rows[4].value\"")
        .doesNotContain("name=\"rows[5].value\"");

    mvc.perform(
            write("/consumption")
                .param("rows[0].rentalUnitId", "8811")
                .param("rows[0].leaseUnitId", "8851")
                .param("rows[0].value", "812,5")
                .param("rows[1].rentalUnitId", "8812")
                .param("rows[1].leaseUnitId", "")
                .param("rows[1].value", "12")
                .with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(PAGE_2025));
    em.flush();

    assertThat(html(get(PAGE_2025), "MANAGEMENT")).contains(">812,5<", ">12<");
    assertThat(html(get(PAGE_2025), "CLERK"))
        .containsPattern("name=\"rows\\[0\\]\\.original\" value=\"812,5\"");
  }

  @Test
  @DisplayName("F-36: a value a colleague saved meanwhile isn't overwritten by an unchanged row")
  void unchangedRowsAreLeftAlone() throws Exception {
    MockHttpServletRequestBuilder first = row("812,5", "");
    mvc.perform(first.with(user("a").roles("CLERK"))).andExpect(redirectedUrl(PAGE_2025));

    mvc.perform(row("", "").with(user("b").roles("CLERK"))).andExpect(redirectedUrl(PAGE_2025));
    em.flush();

    assertThat(html(get(PAGE_2025), "MANAGEMENT")).contains(">812,5<");
    mvc.perform(row("", "812,5").with(user("b").roles("CLERK")));
    em.flush();
    assertThat(html(get(PAGE_2025), "MANAGEMENT")).doesNotContain(">812,5<");
  }

  @Test
  @DisplayName("F-36, F-85: a value a colleague changed meanwhile is not overwritten")
  void changedMeanwhile() throws Exception {
    mvc.perform(row("812,5", "").with(user("a").roles("CLERK")));
    em.flush();

    for (String mine : new String[] {"900", ""}) {
      assertThat(html(row(mine, "700"), "CLERK"))
          .contains("zwischenzeitlich von einem anderen Benutzer geändert")
          .contains("Aktuellen Stand neu laden");
    }
    assertThat(html(row("900", ""), "CLERK")).contains("zwischenzeitlich", "value=\"900\"");
    assertThat(html(get(PAGE_2025), "MANAGEMENT")).contains(">812,5<");
  }

  @Test
  @DisplayName("F-33: quantities keep their unit in a year without deliveries")
  void unitWithoutDelivery() throws Exception {
    assertThat(html(get(PAGE + "?propertyId=8801&year=2026"), "CLERK"))
        .containsSubsequence("31.12.2025", "11.065 kg")
        .contains("value=\"kg\"");
    assertThat(html(get(PAGE + "?propertyId=8801&year=2024"), "CLERK"))
        .as("the first delivery comes later")
        .containsSubsequence("31.12.2024", "9.441 kg");
  }

  @Test
  @DisplayName("F-33: the same new entry saved twice at once gives a hint, not an error page")
  void doubleClick() throws Exception {
    Mockito.doThrow(new DataIntegrityViolationException("uq_fuel_stock_reading"))
        .when(
            AopTestUtils.<FuelEntryService>getUltimateTargetObject(fuelEntries)) // behind security
        .addStockReading(anyLong(), any(), any(), any(), any(), any());

    assertThat(html(reading("", "2025-06-30", "1"), "CLERK")).contains("Aktuellen Stand neu laden");
  }

  @Test
  @DisplayName("F-36, BR-11: a wrong value is marked in its row and stays")
  void consumptionErrors() throws Exception {
    assertThat(html(row("-5", ""), "CLERK"))
        .contains("Bitte einen Verbrauchswert ab 0", "value=\"-5\"", "Vertrag V-CR-1");
  }

  @Test
  @DisplayName("BR-08, F-46: changes in a released period are rejected on every form")
  void released() throws Exception {
    Mockito.doReturn(true).when(lock).isLocked(anyLong(), any(DateRange.class));

    for (MockHttpServletRequestBuilder request :
        new MockHttpServletRequestBuilder[] {
          delivery("", "2025-11-01", "1", "1"), reading("", "2025-06-30", "1"),
          co2("1", "1"), row("5", "")
        }) {
      assertThat(html(request, "CLERK")).contains("freigegeben");
    }
  }

  @Test
  @DisplayName("3.3.1: MANAGEMENT sees no edit controls")
  void managementReadsOnly() throws Exception {
    assertThat(html(get(PAGE_2025), "MANAGEMENT"))
        .doesNotContain("speichern</button>", "Löschen</button>", "Bearbeiten</a>")
        .doesNotContain("name=\"rows[");
    assertThat(html(get(PAGE_2025), "CLERK")).contains("Verbrauchswerte speichern</button>");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/deliveries",
        "/deliveries/1",
        "/deliveries/1/delete",
        "/readings",
        "/readings/1",
        "/readings/1/delete",
        "/co2",
        "/consumption"
      })
  @DisplayName("3.3.1, T-26: MANAGEMENT gets 403 on every change")
  void managementMayNotChange(String path) throws Exception {
    mvc.perform(write(path).param("version", "0").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("F-33: the page opens without parameters and names an unknown property or year")
  void selection() throws Exception {
    assertThat(html(get(PAGE), "CLERK")).contains("Abrechnungsjahr", "Gradtagtabelle");
    assertThat(html(get(PAGE).param("propertyId", "-1"), "CLERK"))
        .contains("Die Liegenschaft wurde nicht gefunden.");
    assertThat(html(get(PAGE).param("year", "99999"), "CLERK"))
        .contains("muss zwischen 2000 und 2100 liegen");
  }

  private static MockHttpServletRequestBuilder write(String path) {
    return post(PAGE + path).with(csrf()).param("propertyId", "8801").param("year", "2025");
  }

  private static MockHttpServletRequestBuilder delivery(
      String path, String date, String quantity, String amount) {
    return write("/deliveries" + path)
        .param("deliveryDate", date)
        .param("quantity", quantity)
        .param("unit", "kg")
        .param("amount", amount);
  }

  private static MockHttpServletRequestBuilder reading(String path, String date, String quantity) {
    return write("/readings" + path).param("readingDate", date).param("quantity", quantity);
  }

  private static MockHttpServletRequestBuilder co2(String amount, String emissions) {
    return write("/co2").param("amount", amount).param("emissions", emissions);
  }

  /** Submits the value of lease unit 8851 (W_1); {@code original} is what the page showed. */
  private static MockHttpServletRequestBuilder row(String value, String original) {
    return write("/consumption")
        .param("rows[0].rentalUnitId", "8811")
        .param("rows[0].leaseUnitId", "8851")
        .param("rows[0].value", value)
        .param("rows[0].original", original);
  }

  private String html(MockHttpServletRequestBuilder request, String role) throws Exception {
    return mvc.perform(request.with(user("test").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }
}

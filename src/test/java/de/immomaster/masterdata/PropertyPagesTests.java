package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Property pages (F-01, UC-02) with synthetic properties; every test is rolled back. */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + PropertyPagesTests.KEY)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "ADMIN") // for the setup; requests set their own user
class PropertyPagesTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN = "DE89370400440532013000";
  private static final String IBAN_GROUPED = "DE89 3704 0044 0532 0130 00";

  @Autowired MockMvc mvc;
  @Autowired PropertyService properties;
  @Autowired RentalUnitService units;

  private long north;
  private long south;

  @BeforeEach
  void createProperties() {
    north = properties.create(data("SPT-N", "Seitentest Nord", "Aachen", IBAN));
    south = properties.create(data("SPT-S", "Seitentest Süd", "Zwickau", null));
    units.create(north, apartment("W1", "65.5"));
    units.create(north, apartment("W2", "65.5"));
    units.create(north, new RentalUnitData("G1", UnitType.GARAGE, null, null, null, null, null));
  }

  @Test
  @DisplayName("F-01, 3.5: the list shows code, name, address, units, total living area and status")
  void list() throws Exception {
    String html = html(get("/properties").param("q", "Seitentest"), "CLERK");

    assertThat(html)
        .contains("2 Liegenschaften", "href=\"/properties/new\"")
        .contains("href=\"/properties/" + north + "\"")
        .containsSubsequence(
            "SPT-N", "Seitentest Nord", "Teststraße 1, 52062 Aachen", ">3<", "131,00 m²", "aktiv")
        .containsSubsequence("SPT-S", "Seitentest Süd", ">0<", "0,00 m²")
        .doesNotContain("DE89", "DE**");
  }

  @Test
  @DisplayName("F-01: the search finds code, name and address; deactivated ones only on request")
  void searchAndStatusFilter() throws Exception {
    // Only the content: the header's property selector lists all active properties.
    assertThat(content(html(get("/properties").param("q", "spt-s"), "CLERK")))
        .contains("1 Liegenschaft", "Seitentest Süd")
        .doesNotContain("Seitentest Nord");
    assertThat(html(get("/properties").param("q", "zwickau"), "CLERK")).contains("SPT-S");

    properties.setActive(south, false, version(south));

    assertThat(html(get("/properties").param("q", "Seitentest"), "CLERK"))
        .contains("SPT-N")
        .doesNotContain("SPT-S");
    assertThat(
            html(get("/properties").param("q", "Seitentest").param("status", "inactive"), "CLERK"))
        .contains("SPT-S", "deaktiviert")
        .doesNotContain("SPT-N");
    assertThat(html(get("/properties").param("q", "Seitentest").param("status", "all"), "CLERK"))
        .contains("SPT-N", "SPT-S");
  }

  @Test
  @DisplayName("3.5: the columns sort in both directions, also with an unknown sort parameter")
  void sort() throws Exception {
    assertOrder("code", "asc", "SPT-N", "SPT-S");
    assertOrder("code", "desc", "SPT-S", "SPT-N");
    assertOrder("units", "asc", "SPT-S", "SPT-N");
    assertOrder("area", "desc", "SPT-N", "SPT-S");
    assertOrder("address", "asc", "SPT-S", "SPT-N");
    assertOrder("nonsense", "asc", "SPT-N", "SPT-S");
  }

  @Test
  @DisplayName("3.5: 25 entries per page, the filter is kept when paging")
  void paging() throws Exception {
    for (int i = 0; i < 26; i++) {
      properties.create(data("BLT-" + i, "Blättertest " + i, "Solingen", null));
    }

    String first = html(get("/properties").param("q", "Blättertest"), "CLERK");
    String second = html(get("/properties").param("q", "Blättertest").param("page", "1"), "CLERK");

    assertThat(rows(first)).isEqualTo(25);
    assertThat(first).contains("Zeige 1–25 von 26", "page=1");
    assertThat(rows(second)).isEqualTo(1);
  }

  @Test
  @DisplayName("F-01, UC-02: creating a property stores all fields and opens the detail page")
  void create() throws Exception {
    String url =
        send(
                form("/properties")
                    .param("code", "SPT-NEU")
                    .param("name", "Neubau Seitentest")
                    .param("street", "Am Markt")
                    .param("houseNumber", "3")
                    .param("postalCode", "42651")
                    .param("city", "Solingen")
                    .param("landlord", "Muster GbR")
                    .param("sender", "Muster GbR, Postfach 1, 42651 Solingen")
                    .param("signatory", "S. Muster")
                    .param("bankAccountIban", IBAN_GROUPED)
                    .param("bankAccountBic", "cobadeffxxx")
                    .param("bankName", "Testbank")
                    .param("heatingType", "Zentralheizung")
                    .param("fuelType", "Gas")
                    .param("heatingConsumptionShare", "62,5")
                    .param("baseCostAllocationKey", "NHN"),
                "CLERK")
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("success", "Liegenschaft angelegt."))
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    long id = Long.parseLong(url.substring("/properties/".length()));

    assertThat(stored(id).data())
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(
            new PropertyData(
                "SPT-NEU",
                "Neubau Seitentest",
                "Am Markt",
                "3",
                "42651",
                "Solingen",
                "Muster GbR",
                "Muster GbR, Postfach 1, 42651 Solingen",
                "S. Muster",
                IBAN,
                "COBADEFFXXX",
                "Testbank",
                "Zentralheizung",
                "Gas",
                new BigDecimal("62.5"),
                BaseCostAllocationKey.NHN));
    assertThat(html(get(url), "CLERK"))
        .contains("Neubau Seitentest", "value=\"" + IBAN_GROUPED + "\"", "value=\"62,5\"")
        .contains("Gesamtwohnfläche", "value=\"0,00 m²\"", "readonly")
        .contains("Diese Liegenschaft hat noch keine Mieteinheiten.");
  }

  @Test
  @DisplayName("F-01, E-06: a new property starts with 70 % and AGT; the groups follow the issue")
  void newForm() throws Exception {
    assertThat(html(get("/properties/new"), "CLERK"))
        .contains("value=\"70\"", "<option value=\"AGT\" selected=\"selected\"")
        .containsSubsequence("Objekt", "Vermieter &amp; Schreiben", "Bankverbindung", "Heizung")
        .contains("Kürzel *", "Bezeichnung *")
        .doesNotContain("name=\"totalLivingArea\"");
  }

  @Test
  @DisplayName(
      "BR-06, BR-07, BR-11: invalid input gives German field messages and stays in the form")
  void validation() throws Exception {
    String html =
        html(
            form("/properties")
                .param("code", "SPT-X")
                .param("name", " ")
                .param("street", "Am Markt")
                .param("houseNumber", "3")
                .param("postalCode", "42651")
                .param("city", "Solingen")
                .param("bankAccountIban", "DE00 1234")
                .param("bankAccountBic", "XYZ")
                .param("heatingConsumptionShare", "80"),
            "CLERK");

    assertThat(html)
        .contains("Bitte die markierten Eingaben prüfen.", "Bitte eine Bezeichnung angeben.")
        .contains("value=\"DE00 1234\"", "value=\"SPT-X\"", "value=\"80\"")
        .contains("Der Verbrauchsanteil der Heizkosten muss zwischen 50 und 70 % liegen.")
        .contains("Bitte eine gültige BIC mit 8 oder 11 Zeichen angeben.")
        .doesNotContain("Exception", "Failed to convert");
    assertThat(error(html, "bankAccountIban")).contains("IBAN");
    assertThat(properties.findByCode("SPT-X")).isEmpty();

    assertThat(
            error(
                html(
                    form("/properties")
                        .param("code", "SPT-X")
                        .param("heatingConsumptionShare", "siebzig"),
                    "CLERK"),
                "heatingConsumptionShare"))
        .contains("Bitte eine Zahl angeben, z. B. 70.");
  }

  @Test
  @DisplayName("F-01, BR-11: a code another property has is rejected at the field")
  void codeTaken() throws Exception {
    String html = html(update(south, "code", "spt-n"), "CLERK");

    assertThat(html).contains("value=\"spt-n\"");
    assertThat(error(html, "code"))
        .contains("Das Kürzel „spt-n“ ist schon an eine andere Liegenschaft vergeben.");
    send(update(south, "code", "SPT-S"), "CLERK")
        .andExpect(flash().attribute("success", "Liegenschaft gespeichert."));
  }

  @Test
  @DisplayName("F-01: changing a property saves the fields and shows a success message")
  void change() throws Exception {
    send(update(south, "name", "Seitentest Süd geändert"), "CLERK")
        .andExpect(redirectedUrl("/properties/" + south))
        .andExpect(flash().attribute("success", "Liegenschaft gespeichert."));

    assertThat(stored(south).data().name()).isEqualTo("Seitentest Süd geändert");
  }

  @Test
  @DisplayName("F-85, T-25: a stale version shows the common hint, keeps the input, saves nothing")
  void staleVersion() throws Exception {
    long stale = version(south) - 1;
    properties.update(south, data("SPT-S", "Seitentest Süd", "Zwickau", null), version(south));

    assertThat(html(update(south, "version", "" + stale, "name", "Zuspaet"), "CLERK"))
        .contains("Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer geändert.")
        .contains("value=\"Zuspaet\"", "Aktuellen Stand neu laden");
    assertThat(stored(south).data().name()).isEqualTo("Seitentest Süd");
  }

  @Test
  @DisplayName(
      "F-01, 3.5: deactivating and reactivating ask for confirmation and switch the status")
  void deactivateAndReactivate() throws Exception {
    assertThat(html(get("/properties/" + south), "CLERK"))
        .containsPattern(
            "action=\"/properties/" + south + "/deactivate\"\\s+data-confirm=\"Liegenschaft deak");

    send(
            form("/properties/" + south + "/deactivate").param("version", "" + version(south)),
            "CLERK")
        .andExpect(redirectedUrl("/properties/" + south))
        .andExpect(flash().attribute("success", "Liegenschaft deaktiviert."));
    assertThat(stored(south).active()).isFalse();
    assertThat(html(get("/properties/" + south), "CLERK"))
        .contains("Diese Liegenschaft ist deaktiviert", "/reactivate");

    send(
            form("/properties/" + south + "/reactivate").param("version", "" + version(south)),
            "CLERK")
        .andExpect(flash().attribute("success", "Liegenschaft wieder aktiviert."));
    assertThat(stored(south).active()).isTrue();
  }

  @Test
  @DisplayName("F-85: deactivating or deleting with a stale version shows the common hint")
  void staleVersionOnStatusChange() throws Exception {
    long stale = version(south) - 1;
    for (String action : List.of("deactivate", "delete")) {
      send(form("/properties/" + south + "/" + action).param("version", "" + stale), "CLERK")
          .andExpect(redirectedUrl("/properties/" + south))
          .andExpect(
              flash()
                  .attribute(
                      "error",
                      org.hamcrest.Matchers.startsWith(
                          "Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer")));
    }
    assertThat(stored(south).active()).isTrue();
  }

  @Test
  @DisplayName("F-01, 3.5: deleting asks for confirmation and removes a property without units")
  void delete() throws Exception {
    assertThat(html(get("/properties/" + south), "CLERK"))
        .containsPattern(
            "action=\"/properties/" + south + "/delete\"\\s+data-confirm=\"Liegenschaft wirkl");

    send(form("/properties/" + south + "/delete").param("version", "" + version(south)), "CLERK")
        .andExpect(redirectedUrl("/properties"))
        .andExpect(flash().attribute("success", "Liegenschaft gelöscht."));

    assertThat(properties.findById(south)).isEmpty();
  }

  @Test
  @DisplayName("BR-10: a property with units can't be deleted; the hint names deactivating")
  void deleteRejected() throws Exception {
    var result =
        send(
                form("/properties/" + north + "/delete").param("version", "" + version(north)),
                "CLERK")
            .andExpect(redirectedUrl("/properties/" + north))
            .andReturn();

    assertThat((String) result.getFlashMap().get("error"))
        .contains("kann nicht gelöscht werden", "deaktivieren");
  }

  @Test
  @DisplayName("F-01, F-02: the detail page lists the units of the property with a link to each")
  void unitsOnDetailPage() throws Exception {
    assertThat(html(get("/properties/" + north), "CLERK"))
        .contains("Mieteinheiten (3)", "value=\"131,00 m²\"")
        .containsSubsequence("G1", "Garage", "W1", "Wohnung", "65,50 m²", "W2")
        .contains("href=\"/properties/" + north + "/units/new\"")
        .contains("href=\"/properties/" + north + "/occupancy\"");
  }

  @Test
  @DisplayName("3.3.1: MANAGEMENT sees no buttons and only the masked IBAN, also in the source")
  void managementReadsOnly() throws Exception {
    String html = html(get("/properties/" + north), "MANAGEMENT");

    assertThat(html)
        .contains("Seitentest Nord", "DE** … 3000", "131,00 m²", "W1")
        .contains("AGT – Wohnfläche × Gradtage (Standard)")
        .doesNotContain(IBAN, IBAN_GROUPED, "Speichern", "Löschen", "Deaktivieren")
        .doesNotContain("/delete", "/deactivate", "/units/new", "<input type=\"text\"");
    assertThat(html(get("/properties"), "MANAGEMENT"))
        .doesNotContain("Neue Liegenschaft", "/properties/new");
  }

  @Test
  @DisplayName("3.3.1: direct write calls of MANAGEMENT are answered with 403")
  void managementMayNotWrite() throws Exception {
    send(get("/properties/new"), "MANAGEMENT").andExpect(status().isForbidden());
    send(form("/properties").param("code", "X"), "MANAGEMENT").andExpect(status().isForbidden());
    send(update(south), "MANAGEMENT").andExpect(status().isForbidden());
    for (String action : List.of("deactivate", "reactivate", "delete")) {
      send(form("/properties/" + south + "/" + action).param("version", "0"), "MANAGEMENT")
          .andExpect(status().isForbidden());
    }
  }

  @Test
  @DisplayName("F-01: an unknown property leads back to the list with a hint")
  void unknownProperty() throws Exception {
    for (var request :
        List.of(
            get("/properties/99999999"),
            form("/properties/99999999").param("name", "X"),
            form("/properties/99999999/deactivate").param("version", "0"),
            form("/properties/99999999/delete").param("version", "0"))) {
      send(request, "CLERK")
          .andExpect(redirectedUrl("/properties"))
          .andExpect(flash().attribute("error", "Die Liegenschaft wurde nicht gefunden."));
    }
  }

  private void assertOrder(String sort, String dir, String... codes) throws Exception {
    String html =
        html(
            get("/properties").param("q", "Seitentest").param("sort", sort).param("dir", dir),
            "CLERK");
    assertThat(html.substring(html.indexOf("<tbody>")))
        .as(sort + " " + dir)
        .containsSubsequence(codes);
  }

  private static long rows(String html) {
    return Pattern.compile("href=\"/properties/\\d+\"").matcher(html).results().count();
  }

  /** The text between the error container of a field and its end. */
  private static String error(String html, String field) {
    int start = html.indexOf("id=\"" + field + "-error\"");
    assertThat(start).as(field).isPositive();
    return html.substring(start, html.indexOf("</div>", start));
  }

  /**
   * A complete change of {@code id} with its current version and stored values; {@code overrides}
   * are name/value pairs that replace them.
   */
  private MockHttpServletRequestBuilder update(long id, String... overrides) {
    PropertyData data = stored(id).data();
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("version", "" + version(id));
    fields.put("code", data.code());
    fields.put("name", data.name());
    fields.put("street", data.street());
    fields.put("houseNumber", data.houseNumber());
    fields.put("postalCode", data.postalCode());
    fields.put("city", data.city());
    fields.put("heatingConsumptionShare", "70");
    fields.put("baseCostAllocationKey", "AGT");
    for (int i = 0; i < overrides.length; i += 2) {
      fields.put(overrides[i], overrides[i + 1]);
    }
    MockHttpServletRequestBuilder request = form("/properties/" + id);
    fields.forEach(request::param);
    return request;
  }

  private long version(long id) {
    return stored(id).version();
  }

  /** Reads as ADMIN, because a request clears the login of the test. */
  private PropertyDetails stored(long id) {
    TestSecurityContextHolder.setAuthentication(
        new TestingAuthenticationToken("setup", null, "ROLE_ADMIN"));
    return properties.findDetails(id).orElseThrow();
  }

  private static MockHttpServletRequestBuilder form(String url) {
    return post(url).with(csrf());
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String role) throws Exception {
    return mvc.perform(request.with(user("test").roles(role)));
  }

  /** The page without the shared header. */
  private static String content(String html) {
    return html.substring(html.indexOf("<main"));
  }

  private String html(MockHttpServletRequestBuilder request, String role) throws Exception {
    return send(request, role)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  static PropertyData data(String code, String name, String city, String iban) {
    return new PropertyData(
        code,
        name,
        "Teststraße",
        "1",
        "Aachen".equals(city) ? "52062" : "08056",
        city,
        null,
        null,
        null,
        iban,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  static RentalUnitData apartment(String code, String area) {
    return new RentalUnitData(
        code, UnitType.APARTMENT, "EG", new BigDecimal(area), null, null, null);
  }
}

package de.immomaster.masterdata;

import static de.immomaster.masterdata.PropertyPagesTests.apartment;
import static de.immomaster.masterdata.PropertyPagesTests.data;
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
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Rental unit pages and blocks (F-02, UC-02) with synthetic units; every test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "ADMIN") // for the setup; requests set their own user
class RentalUnitPagesTests {

  private static final LocalDate APR_1 = LocalDate.of(2026, 4, 1);

  @Autowired MockMvc mvc;
  @Autowired PropertyService properties;
  @Autowired RentalUnitService units;
  @Autowired JdbcTemplate jdbc;

  private long north;
  private long south;
  private long flat;
  private long garage;

  @BeforeEach
  void createUnits() {
    north = properties.create(data("EPT-N", "Einheitentest Nord", "Aachen", null));
    south = properties.create(data("EPT-S", "Einheitentest Süd", "Zwickau", null));
    flat = units.create(north, apartment("ET-W1", "65.5"));
    garage =
        units.create(
            south,
            new RentalUnitData(
                "ET-G1", UnitType.GARAGE, "Hof", null, "Z-1", APR_1, LocalDate.of(2030, 12, 31)));
  }

  @Test
  @DisplayName("F-02, 3.5: the list shows the units of all properties with type and area")
  void list() throws Exception {
    String html = html(get("/units").param("q", "ET-"), "CLERK");

    assertThat(html)
        .contains("2 Mieteinheiten", "href=\"/units/" + flat + "\"")
        .containsSubsequence("Einheitentest Nord", "ET-W1", "Wohnung", "EG", "65,50 m²")
        .containsSubsequence(
            "Einheitentest Süd", "ET-G1", "Garage", "Hof", "01.04.2026", "31.12.2030")
        .doesNotContain("/units/new");
  }

  @Test
  @DisplayName("F-02: the list filters by property and by type; unknown values mean all")
  void filters() throws Exception {
    assertThat(html(get("/units").param("q", "ET-").param("property", "" + south), "CLERK"))
        .contains("ET-G1", "<option value=\"" + south + "\" selected=\"selected\"")
        .doesNotContain(">ET-W1<");
    assertThat(html(get("/units").param("q", "ET-").param("type", "APARTMENT"), "CLERK"))
        .contains("ET-W1")
        .doesNotContain(">ET-G1<");
    assertThat(
            html(
                get("/units").param("q", "ET-").param("property", "x").param("type", "x"), "CLERK"))
        .contains("ET-W1", "ET-G1");
  }

  @Test
  @DisplayName("3.5: the columns sort in both directions")
  void sort() throws Exception {
    assertOrder("property", "desc", "ET-G1", "ET-W1");
    assertOrder("type", "asc", "ET-W1", "ET-G1");
    assertOrder("area", "asc", "ET-W1", "ET-G1");
    assertOrder("area", "desc", "ET-W1", "ET-G1");
    assertOrder("rentable-from", "asc", "ET-G1", "ET-W1");
  }

  @Test
  @DisplayName("3.5: 25 units per page, the filters are kept when paging")
  void paging() throws Exception {
    for (int i = 0; i < 26; i++) {
      units.create(
          south, new RentalUnitData("BLT-" + i, UnitType.STORAGE, null, null, null, null, null));
    }

    String first = html(get("/units").param("q", "BLT-").param("type", "STORAGE"), "CLERK");
    String second =
        html(get("/units").param("q", "BLT-").param("type", "STORAGE").param("page", "1"), "CLERK");

    assertThat(first).contains("Zeige 1–25 von 26", "type=STORAGE", "page=1");
    assertThat(second).contains("Zeige 26–26 von 26");
  }

  @Test
  @DisplayName("F-02, UC-02: a unit is created from its property and opens the detail page")
  void create() throws Exception {
    assertThat(html(get("/properties/" + north + "/units/new"), "CLERK"))
        .contains(
            "Neue Mieteinheit", "Einheitentest Nord", "Kürzel *", "Typ *", "Pflicht bei Wohnungen")
        .contains("<option value=\"PARKING_SPACE\">Stellplatz</option>")
        .doesNotContain("Sperre hinzufügen");

    String url =
        send(
                form("/properties/" + north + "/units")
                    .param("code", "ET-W2")
                    .param("unitType", "APARTMENT")
                    .param("location", "1. OG rechts")
                    .param("livingArea", "72,25")
                    .param("meterNumbers", "WZ-7")
                    .param("rentableFrom", "2026-01-01")
                    .param("rentableUntil", "31.12.2027"),
                "CLERK")
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("success", "Mieteinheit angelegt."))
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    long id = Long.parseLong(url.substring("/units/".length()));

    RentalUnitDetails saved = stored(id);
    assertThat(saved.propertyId()).isEqualTo(north);
    assertThat(saved.data())
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(
            new RentalUnitData(
                "ET-W2",
                UnitType.APARTMENT,
                "1. OG rechts",
                new BigDecimal("72.25"),
                "WZ-7",
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2027, 12, 31)));
    assertThat(html(get(url), "CLERK"))
        .contains("Mieteinheit ET-W2", "value=\"72,25\"", "Wohnfläche *", "Sperre hinzufügen");
  }

  @Test
  @DisplayName("BR-01, BR-11: apartments need a living area; messages are German, input stays")
  void validation() throws Exception {
    String html =
        html(
            form("/properties/" + north + "/units")
                .param("code", "ET;W3")
                .param("unitType", "APARTMENT")
                .param("location", "DG")
                .param("rentableFrom", "2026-05-01")
                .param("rentableUntil", "2026-04-30"),
            "CLERK");

    assertThat(html)
        .contains(
            "Bitte die markierten Eingaben prüfen.", "Bei Wohnungen ist die Wohnfläche Pflicht.")
        .contains("„Vermietbar bis“ darf nicht vor „vermietbar ab“ liegen.")
        .contains("Das Kürzel darf kein „|“, kein „;“ und kein „:“ enthalten.")
        .contains("value=\"ET;W3\"", "value=\"DG\"", "value=\"2026-04-30\"", "Wohnfläche *")
        .doesNotContain("Exception", "Failed to convert");
    assertThat(livingAreaInput(html)).contains("required=\"required\"");

    String wrongNumber =
        html(
            form("/properties/" + north + "/units")
                .param("code", "ET-W3")
                .param("unitType", "APARTMENT")
                .param("livingArea", "gross"),
            "CLERK");
    assertThat(wrongNumber)
        .contains("Bitte eine Zahl angeben, z. B. 65,50.", "value=\"gross\"")
        .doesNotContain("Bei Wohnungen ist die Wohnfläche Pflicht.");
    assertThat(units.findByCode(north, "ET-W3")).isEmpty();
  }

  @Test
  @DisplayName("F-02, BR-01: other types need no living area; a taken code is shown at the field")
  void otherTypesAndTakenCode() throws Exception {
    send(
            form("/properties/" + north + "/units")
                .param("code", "ET-S1")
                .param("unitType", "PARKING_SPACE"),
            "CLERK")
        .andExpect(flash().attribute("success", "Mieteinheit angelegt."));

    String html =
        html(
            form("/properties/" + north + "/units")
                .param("code", "et-w1")
                .param("unitType", "STORAGE"),
            "CLERK");
    assertThat(html).contains("value=\"et-w1\"");
    assertThat(html.substring(html.indexOf("id=\"code-error\"")))
        .startsWith("id=\"code-error\">")
        .contains("Das Kürzel „et-w1“ ist in dieser Liegenschaft schon vergeben.");

    send(
            form("/properties/" + south + "/units")
                .param("code", "ET-W1")
                .param("unitType", "STORAGE")
                .param("livingArea", "1.250"),
            "CLERK")
        .andExpect(flash().attribute("success", "Mieteinheit angelegt."));
    assertThat(stored(units.findByCode(south, "ET-W1").orElseThrow().id()).data().livingArea())
        .as("the same code in another property; a point groups thousands")
        .isEqualByComparingTo("1250");
  }

  @Test
  @DisplayName("F-02, F-85: changing a unit; a stale version shows the common hint")
  void change() throws Exception {
    send(update(garage, version(garage)).param("location", "Hof links"), "CLERK")
        .andExpect(redirectedUrl("/units/" + garage))
        .andExpect(flash().attribute("success", "Mieteinheit gespeichert."));
    assertThat(stored(garage).data().location()).isEqualTo("Hof links");

    assertThat(html(update(garage, version(garage) - 1).param("location", "Zuspaet"), "CLERK"))
        .contains("Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer geändert.")
        .contains("value=\"Zuspaet\"", "Aktuellen Stand neu laden");
    assertThat(stored(garage).data().location()).isEqualTo("Hof links");
  }

  @Test
  @DisplayName("F-02: blocks are added, changed and removed with period and reason")
  void blocks() throws Exception {
    send(
            form("/units/" + flat + "/blocks")
                .param("validFrom", "2026-04-01")
                .param("validTo", "30.06.2026")
                .param("reason", "Renovierung"),
            "CLERK")
        .andExpect(redirectedUrl("/units/" + flat))
        .andExpect(flash().attribute("success", "Sperre hinzugefügt."));
    UnitBlockDetails block = stored(flat).blocks().getFirst();
    assertThat(block.data())
        .isEqualTo(new UnitBlockData(APR_1, LocalDate.of(2026, 6, 30), "Renovierung"));
    assertThat(html(get("/units/" + flat), "CLERK"))
        .contains("action=\"/units/" + flat + "/blocks/" + block.id() + "\"")
        .contains("value=\"Renovierung\"", "data-confirm=\"Sperre entfernen?");

    send(
            form("/units/" + flat + "/blocks/" + block.id())
                .param("version", "" + block.version())
                .param("validFrom", "2026-04-01")
                .param("validTo", "")
                .param("reason", "Wasserschaden"),
            "CLERK")
        .andExpect(flash().attribute("success", "Sperre gespeichert."));
    block = stored(flat).blocks().getFirst();
    assertThat(block.data()).isEqualTo(new UnitBlockData(APR_1, null, "Wasserschaden"));

    send(
            form("/units/" + flat + "/blocks/" + block.id() + "/delete")
                .param("version", "" + block.version()),
            "CLERK")
        .andExpect(flash().attribute("success", "Sperre entfernt."));
    assertThat(stored(flat).blocks()).isEmpty();
  }

  @Test
  @DisplayName("F-02, BR-11: a wrong block shows its messages at that block and keeps the input")
  void blockValidation() throws Exception {
    long blockId = units.addBlock(flat, new UnitBlockData(APR_1, null, "Renovierung"));

    String html =
        html(
            form("/units/" + flat + "/blocks/" + blockId)
                .param("version", "" + stored(flat).blocks().getFirst().version())
                .param("validFrom", "2026-04-01")
                .param("validTo", "2026-03-01")
                .param("reason", "Neuer Grund"),
            "CLERK");

    assertThat(html)
        .contains(
            "Bitte die markierten Eingaben prüfen.",
            "value=\"2026-03-01\"",
            "value=\"Neuer Grund\"")
        .containsPattern(
            "id=\"block-"
                + blockId
                + "-validTo-error\">Das Ende der Sperre darf nicht vor dem Beginn");
    assertThat(stored(flat).blocks().getFirst().data().reason()).isEqualTo("Renovierung");

    assertThat(html(form("/units/" + flat + "/blocks").param("validFrom", "1.4.26"), "CLERK"))
        .contains("id=\"block-new-validFrom-error\">Bitte ein gültiges Datum angeben")
        .contains("id=\"block-new-reason-error\">Bitte einen Grund für die Sperre angeben.");
  }

  @Test
  @DisplayName("F-02: a block of another unit can't be changed through this unit")
  void foreignBlock() throws Exception {
    long blockId = units.addBlock(garage, new UnitBlockData(APR_1, null, "Renovierung"));

    send(form("/units/" + flat + "/blocks/" + blockId + "/delete").param("version", "0"), "CLERK")
        .andExpect(redirectedUrl("/units/" + flat))
        .andExpect(flash().attribute("error", "Die Sperre wurde nicht gefunden."));
    assertThat(stored(garage).blocks()).hasSize(1);
  }

  @Test
  @DisplayName("F-02: deleting a unit asks for confirmation and leads back to its property")
  void delete() throws Exception {
    assertThat(html(get("/units/" + garage), "CLERK"))
        .containsPattern(
            "action=\"/units/" + garage + "/delete\"\\s+data-confirm=\"Mieteinheit wirkl");

    send(form("/units/" + garage + "/delete").param("version", "" + version(garage)), "CLERK")
        .andExpect(redirectedUrl("/properties/" + south))
        .andExpect(flash().attribute("success", "Mieteinheit gelöscht."));
    assertThat(units.findById(garage)).isEmpty();
  }

  @Test
  @DisplayName("BR-10: a unit with a lease can't be deleted; the hint names \"vermietbar bis\"")
  void deleteRejected() throws Exception {
    long leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-EPT-1', 'RESIDENTIAL', DATE '2026-01-01') RETURNING id",
            Long.class);
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)"
            + " VALUES (?, ?, 1, DATE '2026-01-01')",
        leaseId,
        flat);

    var result =
        send(form("/units/" + flat + "/delete").param("version", "" + version(flat)), "CLERK")
            .andExpect(redirectedUrl("/units/" + flat))
            .andReturn();

    assertThat((String) result.getFlashMap().get("error"))
        .contains("kann nicht gelöscht", "vermietbar bis");
  }

  @Test
  @DisplayName("3.3.1: MANAGEMENT reads units and blocks without any form or button")
  void managementReadsOnly() throws Exception {
    units.addBlock(flat, new UnitBlockData(APR_1, null, "Renovierung"));

    assertThat(html(get("/units/" + flat), "MANAGEMENT"))
        .contains("ET-W1", "Wohnung", "65,50 m²", "01.04.2026", "offen", "Renovierung")
        .doesNotContain("Speichern", "Löschen", "Entfernen", "Sperre hinzufügen")
        .doesNotContain("<input type=\"text\"", "<input type=\"date\"");
  }

  @Test
  @DisplayName("3.3.1: direct write calls of MANAGEMENT are answered with 403")
  void managementMayNotWrite() throws Exception {
    for (var request :
        List.of(
            get("/properties/" + north + "/units/new"),
            form("/properties/" + north + "/units").param("code", "X"),
            form("/units/" + flat).param("version", "0"),
            form("/units/" + flat + "/delete").param("version", "0"),
            form("/units/" + flat + "/blocks").param("reason", "X"),
            form("/units/" + flat + "/blocks/1").param("version", "0"),
            form("/units/" + flat + "/blocks/1/delete").param("version", "0"))) {
      send(request, "MANAGEMENT").andExpect(status().isForbidden());
    }
  }

  @Test
  @DisplayName("F-02: an unknown unit or property leads back to the list with a hint")
  void unknown() throws Exception {
    send(get("/units/99999999"), "CLERK")
        .andExpect(redirectedUrl("/units"))
        .andExpect(flash().attribute("error", "Die Mieteinheit wurde nicht gefunden."));
    send(form("/units/99999999/delete").param("version", "0"), "CLERK")
        .andExpect(redirectedUrl("/units"));
    send(get("/properties/99999999/units/new"), "CLERK")
        .andExpect(redirectedUrl("/properties"))
        .andExpect(flash().attribute("error", "Die Liegenschaft wurde nicht gefunden."));
  }

  /** The input element of the living area. */
  private static String livingAreaInput(String html) {
    return Pattern.compile("<input[^>]*id=\"livingArea\"[^>]*>")
        .matcher(html)
        .results()
        .findFirst()
        .orElseThrow()
        .group();
  }

  private void assertOrder(String sort, String dir, String... codes) throws Exception {
    String html =
        html(get("/units").param("q", "ET-").param("sort", sort).param("dir", dir), "CLERK");
    assertThat(html.substring(html.indexOf("<tbody>")))
        .as(sort + " " + dir)
        .containsSubsequence(codes);
  }

  /** A complete change of {@code id} with the stored values, except the location. */
  private MockHttpServletRequestBuilder update(long id, long version) {
    RentalUnitData data = stored(id).data();
    return form("/units/" + id)
        .param("version", "" + version)
        .param("code", data.code())
        .param("unitType", data.unitType().name());
  }

  private long version(long id) {
    return stored(id).version();
  }

  /** Reads as ADMIN, because a request clears the login of the test. */
  private RentalUnitDetails stored(long id) {
    TestSecurityContextHolder.setAuthentication(
        new TestingAuthenticationToken("setup", null, "ROLE_ADMIN"));
    return units.findDetails(id).orElseThrow();
  }

  private static MockHttpServletRequestBuilder form(String url) {
    return post(url).with(csrf());
  }

  private ResultActions send(MockHttpServletRequestBuilder request, String role) throws Exception {
    return mvc.perform(request.with(user("test").roles(role)));
  }

  private String html(MockHttpServletRequestBuilder request, String role) throws Exception {
    return send(request, role)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }
}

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
import jakarta.persistence.EntityManager;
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

/** Person pages (F-04, UC-03) with synthetic persons; every test is rolled back. */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + PersonPagesTests.KEY)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "ADMIN") // for the setup; requests set their own user
class PersonPagesTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN = "DE89370400440532013000";
  private static final String IBAN_GROUPED = "DE89 3704 0044 0532 0130 00";

  @Autowired MockMvc mvc;
  @Autowired PersonService persons;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  private long anna;
  private long bert;

  @BeforeEach
  void createPersons() {
    anna = persons.create(data("PP-2", "Frau", "Anna", "Seitentest", "Zwickau", IBAN));
    bert = persons.create(data("PP-1", "Herr", "Bert", "Seitentest", "Aachen", null));
  }

  @Test
  @DisplayName(
      "F-04, 3.5: the list shows number, name, city, phone and e-mail and links the person")
  void list() throws Exception {
    String html = html(get("/persons").param("q", "Seitentest"), "CLERK");

    assertThat(html)
        .contains("2 Personen", "href=\"/persons/new\"", "href=\"/persons/" + anna + "\"")
        .containsSubsequence(
            "PP-2", "Seitentest, Anna", "Zwickau", "0151 2", "anna@example.org", "PP-1")
        .doesNotContain("DE89", "DE**");
  }

  @Test
  @DisplayName("F-04: the search finds first, last and full names and the number, no wildcards")
  void search() throws Exception {
    for (String query : List.of("anna", "Anna Seitentest", "seitentest anna", "Seitentest, Anna")) {
      assertThat(html(get("/persons").param("q", query), "CLERK"))
          .as(query)
          .contains("PP-2")
          .doesNotContain("PP-1");
    }
    assertThat(html(get("/persons").param("q", "pp-1"), "CLERK"))
        .contains("Seitentest, Bert", "1 Person");
    assertThat(html(get("/persons").param("q", "Seiten%test"), "CLERK"))
        .contains("Keine Personen für diese Auswahl.");
  }

  @Test
  @DisplayName("3.5: every column sorts in both directions, also with an unknown sort parameter")
  void sort() throws Exception {
    assertOrder("number", "asc", "PP-1", "PP-2");
    assertOrder("number", "desc", "PP-2", "PP-1");
    assertOrder("name", "asc", "PP-2", "PP-1");
    assertOrder("name", "desc", "PP-1", "PP-2");
    assertOrder("city", "asc", "PP-1", "PP-2");
    assertOrder("phone", "desc", "PP-2", "PP-1");
    assertOrder("email", "desc", "PP-1", "PP-2");
    assertOrder("nonsense", "asc", "PP-2", "PP-1");
  }

  @Test
  @DisplayName("3.5: persons without a city come last in both directions")
  void emptyValuesLast() throws Exception {
    persons.create(data("PP-3", null, "Cleo", "Seitentest", null, null));

    assertOrder("city", "asc", "PP-1", "PP-2", "PP-3");
    assertOrder("city", "desc", "PP-2", "PP-1", "PP-3");
  }

  @Test
  @DisplayName("F-04, F-85: after an input error, deleting still uses the version the user opened")
  void deleteAfterErrorKeepsVersion() throws Exception {
    long opened = version(bert) - 1; // someone else saved meanwhile

    assertThat(
            html(
                form("/persons/" + bert).param("version", "" + opened).param("lastName", ""),
                "CLERK"))
        .contains("Bitte einen Nachnamen angeben.")
        .contains("name=\"version\" value=\"" + opened + "\"")
        .doesNotContain("name=\"version\" value=\"" + (opened + 1) + "\"");
  }

  @Test
  @DisplayName("3.5: 25 entries per page, the filter is kept when paging")
  void paging() throws Exception {
    for (int i = 0; i < 26; i++) {
      persons.create(data(null, null, "Nr" + i, "Blättertest", null, null));
    }

    String first = html(get("/persons").param("q", "Blättertest"), "CLERK");
    String second = html(get("/persons").param("q", "Blättertest").param("page", "1"), "CLERK");

    assertThat(rows(first)).isEqualTo(25);
    assertThat(first).contains("Zeige 1–25 von 26", "page=1");
    assertThat(rows(second)).isEqualTo(1);
    assertThat(html(get("/persons").param("page", "2147483647"), "CLERK"))
        .contains("Keine Einträge auf dieser Seite");
  }

  @Test
  @DisplayName("F-82: anonymized persons are listed only on request and are read-only")
  void anonymized() throws Exception {
    persons.anonymize(anna, LocalDate.of(2026, 12, 1));
    String number = "ANONYM-" + anna;

    assertThat(html(get("/persons").param("q", number), "CLERK")).doesNotContain(">" + number);
    assertThat(html(get("/persons").param("q", number).param("anonymized", "true"), "CLERK"))
        .contains(">" + number, ">anonymisiert</span>");
    assertThat(html(get("/persons/" + anna), "ADMIN"))
        .contains("Diese Person wurde am 01.12.2026 anonymisiert")
        .doesNotContain("Speichern", "/delete", "Briefanrede");
  }

  @Test
  @DisplayName("F-04, UC-03: creating a person stores all fields and opens the detail page")
  void create() throws Exception {
    String url =
        send(
                form("/persons")
                    .param("salutation", "Frau")
                    .param("title", "Dr.")
                    .param("firstName", "Clara")
                    .param("lastName", "Neutest")
                    .param("birthDate", "1985-10-06")
                    .param("phone", "0212 1")
                    .param("mobile", "0151 1")
                    .param("email", "clara@example.org")
                    .param("street", "Teststraße")
                    .param("houseNumber", "5a")
                    .param("postalCode", "42651")
                    .param("city", "Solingen")
                    .param("iban", IBAN_GROUPED)
                    .param("bic", "cobadeffxxx")
                    .param("directDebitMandate", "true")
                    .param("identityVerifiedOn", "01.12.2025")
                    .param("identityVerifiedBy", "S. Muster"),
                "CLERK")
            .andExpect(status().is3xxRedirection())
            .andExpect(flash().attribute("success", "Person angelegt."))
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    long id = Long.parseLong(url.substring("/persons/".length()));

    PersonData saved = stored(id).data();
    assertThat(saved)
        .usingRecursiveComparison()
        .ignoringFields("personNumber")
        .isEqualTo(
            new PersonData(
                null,
                "Frau",
                "Dr.",
                "Clara",
                "Neutest",
                LocalDate.of(1985, 10, 6),
                "0212 1",
                "0151 1",
                "clara@example.org",
                "Teststraße",
                "5a",
                "42651",
                "Solingen",
                IBAN,
                "COBADEFFXXX",
                true,
                LocalDate.of(2025, 12, 1),
                "S. Muster"));
    assertThat(saved.personNumber()).startsWith("P-");
    assertThat(html(get(url), "CLERK"))
        .contains("Frau Dr. Clara Neutest", "Teststraße 5a", "42651 Solingen")
        .contains("Sehr geehrte Frau Dr. Neutest,", "value=\"" + IBAN_GROUPED + "\"")
        .contains("value=\"1985-10-06\"", "checked=\"checked\"");
  }

  @Test
  @DisplayName(
      "T-32, BR-06, BR-11: invalid input gives German field messages and stays in the form")
  void validation() throws Exception {
    String html =
        html(
            form("/persons")
                .param("firstName", "Clara")
                .param("lastName", " ")
                .param("iban", "DE00 1234")
                .param("birthDate", "31.02.1985")
                .param("identityVerifiedOn", "0025-12-01")
                .param("email", "clara"),
            "CLERK");

    assertThat(html)
        .contains("Bitte die markierten Eingaben prüfen.", "Bitte einen Nachnamen angeben.")
        .contains("value=\"DE00 1234\"", "value=\"Clara\"", "value=\"clara\"")
        .contains("Bitte eine gültige E-Mail-Adresse angeben")
        .doesNotContain("Exception", "Failed to convert");
    assertThat(error(html, "iban")).contains("IBAN");
    assertThat(error(html, "birthDate")).contains("Bitte ein gültiges Datum angeben");
    assertThat(error(html, "identityVerifiedOn")).contains("Bitte ein gültiges Datum angeben");
  }

  @Test
  @DisplayName("F-04: changing a person; without a number in the form the number stays")
  void update() throws Exception {
    send(
            form("/persons/" + bert)
                .param("version", "" + version(bert))
                .param("firstName", "Bert")
                .param("lastName", "Geändert"),
            "CLERK")
        .andExpect(redirectedUrl("/persons/" + bert))
        .andExpect(flash().attribute("success", "Person gespeichert."));

    PersonData saved = stored(bert).data();
    assertThat(saved.lastName()).isEqualTo("Geändert");
    assertThat(saved.personNumber()).isEqualTo("PP-1");
  }

  @Test
  @DisplayName("F-04: a number someone else has is rejected with the hint of the service")
  void numberTaken() throws Exception {
    assertThat(
            html(
                form("/persons/" + bert)
                    .param("version", "" + version(bert))
                    .param("personNumber", "pp-2")
                    .param("lastName", "Seitentest"),
                "CLERK"))
        .contains("ist schon an eine andere Person vergeben", "value=\"pp-2\"");
  }

  @Test
  @DisplayName("F-85, T-25: a stale version shows the common hint, keeps the input, saves nothing")
  void staleVersion() throws Exception {
    long stale = version(bert) - 1;

    assertThat(
            html(
                form("/persons/" + bert).param("version", "" + stale).param("lastName", "Zuspaet"),
                "CLERK"))
        .contains("Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer geändert.")
        .contains("value=\"Zuspaet\"", "Aktuellen Stand neu laden");
    assertThat(stored(bert).data().lastName()).isEqualTo("Seitentest");
  }

  @Test
  @DisplayName("F-04, 3.5: deleting asks for confirmation and removes the person")
  void delete() throws Exception {
    assertThat(html(get("/persons/" + bert), "CLERK"))
        .containsPattern("action=\"/persons/" + bert + "/delete\"\\s+data-confirm=\"Person wirkl");

    send(form("/persons/" + bert + "/delete").param("version", "" + version(bert)), "CLERK")
        .andExpect(redirectedUrl("/persons"))
        .andExpect(flash().attribute("success", "Person gelöscht."));

    assertThat(persons.findById(bert)).isEmpty();
  }

  @Test
  @DisplayName("BR-10: a party of a lease can't be deleted; the hint of the service is shown")
  void deleteParty() throws Exception {
    em.flush();
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (13901, 'V-PP-1', 'RESIDENTIAL', '2025-01-01',"
            + " FALSE)");
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (13901, ?, 'MAIN_TENANT', '2025-01-01')",
        bert);

    var result =
        send(form("/persons/" + bert + "/delete").param("version", "" + version(bert)), "CLERK")
            .andExpect(redirectedUrl("/persons/" + bert))
            .andReturn();

    assertThat((String) result.getFlashMap().get("error")).contains("Partei eines Mietvertrags");
  }

  @Test
  @DisplayName(
      "T-26, 3.3.1: MANAGEMENT sees no buttons and only the masked IBAN, also in the source")
  void managementReadsOnly() throws Exception {
    String html = html(get("/persons/" + anna), "MANAGEMENT");

    assertThat(html)
        .contains("Anna", "Zwickau", "DE** … 3000", "Sehr geehrte Frau Seitentest,")
        .doesNotContain(
            IBAN, IBAN_GROUPED, "Speichern", "Löschen", "/delete", "<input type=\"text\"");
    assertThat(html(get("/persons"), "MANAGEMENT")).doesNotContain("Neue Person", "/persons/new");
  }

  @Test
  @DisplayName("T-26: direct write calls of MANAGEMENT are answered with 403")
  void managementMayNotWrite() throws Exception {
    send(get("/persons/new"), "MANAGEMENT").andExpect(status().isForbidden());
    send(form("/persons").param("lastName", "X"), "MANAGEMENT").andExpect(status().isForbidden());
    send(form("/persons/" + bert).param("version", "0").param("lastName", "X"), "MANAGEMENT")
        .andExpect(status().isForbidden());
    send(form("/persons/" + bert + "/delete").param("version", "0"), "MANAGEMENT")
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("E-12: the form has no field for an ID card number")
  void noIdCardNumber() throws Exception {
    assertThat(
            Pattern.compile("name=\"([^\"]+)\"")
                .matcher(html(get("/persons/new"), "CLERK"))
                .results()
                .map(m -> m.group(1))
                .filter(name -> !name.startsWith("_")))
        .contains("lastName", "identityVerifiedOn", "identityVerifiedBy")
        .noneMatch(name -> name.toLowerCase().contains("card") || name.contains("idNumber"));
  }

  @Test
  @DisplayName("F-04: an unknown person leads back to the list with a hint")
  void unknownPerson() throws Exception {
    for (var request :
        List.of(
            get("/persons/99999999"),
            form("/persons/99999999").param("lastName", "X"),
            form("/persons/99999999/delete").param("version", "0"))) {
      send(request, "CLERK")
          .andExpect(redirectedUrl("/persons"))
          .andExpect(flash().attribute("error", "Die Person wurde nicht gefunden."));
    }
  }

  private void assertOrder(String sort, String dir, String... numbers) throws Exception {
    String html =
        html(
            get("/persons").param("q", "Seitentest").param("sort", sort).param("dir", dir),
            "CLERK");
    assertThat(html.substring(html.indexOf("<tbody>")))
        .as(sort + " " + dir)
        .containsSubsequence(numbers);
  }

  private static long rows(String html) {
    return Pattern.compile("href=\"/persons/\\d+\"").matcher(html).results().count();
  }

  /** The text between the error container of a field and the next closing tag pair. */
  private static String error(String html, String field) {
    int start = html.indexOf("id=\"" + field + "-error\"");
    assertThat(start).as(field).isPositive();
    return html.substring(start, html.indexOf("</div>", start));
  }

  private long version(long id) {
    return stored(id).version();
  }

  /** Reads as ADMIN, because a request clears the login of the test. */
  private PersonDetails stored(long id) {
    TestSecurityContextHolder.setAuthentication(
        new TestingAuthenticationToken("setup", null, "ROLE_ADMIN"));
    return persons.findDetails(id).orElseThrow();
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

  private static PersonData data(
      String number, String salutation, String first, String last, String city, String iban) {
    return new PersonData(
        number,
        salutation,
        null,
        first,
        last,
        null,
        null,
        "Anna".equals(first) ? "0151 2" : "0151 1",
        first.toLowerCase() + "@example.org",
        null,
        null,
        null,
        city,
        iban,
        null,
        false,
        null,
        null);
  }
}

package de.immomaster.lease.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.period.SettlementLock;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-10, F-16, UC-04, figure 9: the wizard „Mietvertrag anlegen“ in the browser. Fixture {@code
 * lease/lease-write.sql}: property 8701 „Anlegehaus“ with EG_L (58 m², held by V-2025-013 from
 * 01.08.2025), GA_1 and SP_1; property 8702 with OG; persons 8721 and 8722. Rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Sql("/lease/lease-write.sql")
@Import(TestcontainersConfiguration.class)
class LeaseWizardPagesTests {

  private static final String NEW = "/leases/new";
  private static final Pattern CREATED = Pattern.compile("/leases/(\\d+)/created");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  /** Step 1 of a residential lease on EG_L before V-2025-013 starts: free. */
  private static Map<String, String> residentialBeforeOccupant() {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("propertyId", "8701");
    fields.put("propertyPreset", "true");
    fields.put("leaseType", "RESIDENTIAL");
    fields.put("startDate", "2025-01-01");
    fields.put("endDate", "2025-07-31");
    fields.put("openEnded", "false");
    fields.put("noticePeriodMonths", "3");
    fields.put("remark", "Übergabe am 31.12.2024");
    fields.put("units[0].rentalUnitId", "8711");
    fields.put("units[0].share", "1");
    return fields;
  }

  private static Map<String, String> withPartyAndConditions(Map<String, String> fields) {
    fields.put("parties[0].personId", "8721");
    fields.put("parties[0].role", "MAIN_TENANT");
    fields.put("baseRent", "580,00");
    fields.put("prepaymentOperating", "120");
    fields.put("prepaymentHeating", "80,00");
    fields.put("householdSize", "2");
    return fields;
  }

  private static MockHttpServletRequestBuilder step(
      int step, String action, Map<String, String> fields) {
    MockHttpServletRequestBuilder request =
        post(NEW)
            .with(user("clerk").roles("CLERK"))
            .with(csrf())
            .param("step", String.valueOf(step))
            .param("action", action);
    fields.forEach(request::param);
    return request;
  }

  private static String html(MvcResult result) {
    return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private String page(MockHttpServletRequestBuilder request) throws Exception {
    return html(mvc.perform(request).andExpect(status().isOk()).andReturn());
  }

  private int leaseCount() {
    return jdbc.queryForObject("SELECT count(*) FROM lease", Integer.class);
  }

  @Test
  @DisplayName(
      "F-10, UC-04: steps 1–4, then the lease is created and the summary shows number, gross rent and €/m²")
  void happyPath() throws Exception {
    String start = page(get(NEW).param("propertyId", "8701").with(user("clerk").roles("CLERK")));
    assertThat(start)
        .contains("Mietvertrag anlegen", "Schritt 1 von 4", "Anlegehaus, Solingen")
        .contains("EG_L – Wohnung, 58 m²", "GA_1 – Garage", "SP_1 – Stellplatz")
        .doesNotContain("OG – Wohnung")
        .contains("3 Monate (§ 573c BGB)", "unbefristeter Vertrag", "Bemerkung");

    Map<String, String> fields = residentialBeforeOccupant();
    fields.put("leaseNumber", "");
    assertThat(page(step(1, "next", fields)))
        .contains("Schritt 2 von 4", "Person suchen")
        .as("no draft yet")
        .doesNotContain("· Entwurf");
    fields.remove("leaseNumber");

    assertThat(page(step(2, "search", fields).param("personQuery", "Anlege")))
        .contains("Anna Anlegemieterin", "Bernd Anlegemieter", "hinzufügen");
    assertThat(page(step(2, "addParty:8721", fields)))
        .contains("Anna Anlegemieterin", "Hauptmieter");

    withPartyAndConditions(fields);
    assertThat(page(step(2, "next", fields))).contains("Schritt 3 von 4", "Zusatzmiete EG_L");
    assertThat(page(step(3, "next", fields)))
        .contains("Schritt 4 von 4", "wird beim Anlegen vergeben")
        .contains("200,00 €", "780,00 €", "10,00 €/m²")
        .contains("01.01.2025 bis 31.07.2025");
    assertThat(leaseCount()).as("moving between steps saves nothing").isEqualTo(3);

    MvcResult created = mvc.perform(step(4, "create", fields)).andReturn();
    String location = created.getResponse().getRedirectedUrl();
    assertThat(location).matches(CREATED);
    Matcher id = CREATED.matcher(location);
    assertThat(id.matches()).isTrue();
    assertThat(
            jdbc.queryForMap(
                "SELECT lease_number, draft, remark FROM lease WHERE id = ?",
                Long.valueOf(id.group(1))))
        .containsEntry("lease_number", "V-2025-014")
        .containsEntry("draft", false)
        .containsEntry("remark", "Übergabe am 31.12.2024");

    assertThat(page(get(location).with(user("clerk").roles("CLERK"))))
        .contains("Der Mietvertrag V-2025-014 wurde angelegt")
        .contains("EG_L – Wohnung, 58 m², Anteil 1", "Anna Anlegemieterin")
        .contains("580,00 €", "200,00 €", "780,00 €", "10,00 €/m²");
  }

  @Test
  @DisplayName(
      "F-16, UC-04 7a, figure 9: an occupied unit is marked in step 1 with timeline and free units")
  void occupancyConflictInStepOne() throws Exception {
    Map<String, String> fields = residentialBeforeOccupant();
    fields.put("startDate", "2025-12-01");
    fields.put("openEnded", "true");
    fields.remove("endDate");

    String page = page(step(1, "next", fields));

    assertThat(page)
        .contains("Schritt 1 von 4", "Bitte korrigieren Sie 1 Eingabe")
        .contains("Die Einheit ist im gewählten Zeitraum bereits belegt.")
        .contains("Einheit EG_L ist", "V-2025-013", "Wählen Sie einen Beginn ab dem Vertragsende")
        .contains("Belegung EG_L", "planned conflict", "ab 01.12.")
        .contains("Freie Einheiten zum 01.12.2025", "GA_1", "SP_1", "übernehmen")
        .contains("value=\"take:0:8712\"");
    assertThat(leaseCount()).isEqualTo(3);

    String taken = page(step(1, "take:0:8712", fields));
    assertThat(taken).containsPattern("<option value=\"8712\" selected=\"selected\">GA_1");
  }

  @Test
  @DisplayName("BR-11: wrong input stays in step 1 with German field messages")
  void validationErrorsInStepOne() throws Exception {
    Map<String, String> fields = residentialBeforeOccupant();
    fields.remove("leaseType");
    fields.put("startDate", "kein Datum");
    fields.put("units[0].share", "1,5");

    String page = page(step(1, "next", fields));

    assertThat(page)
        .contains("Schritt 1 von 4", "Bitte korrigieren Sie 3 Eingaben")
        .contains("Bitte die Vertragsart wählen.")
        .contains("Bitte ein gültiges Datum im Format TT.MM.JJJJ eingeben.")
        .contains("Bitte einen Anteil größer 0 und höchstens 1 eingeben, z. B. 0,5.")
        .contains("value=\"kein Datum\"");
  }

  @Test
  @DisplayName("BR-11: a wrong amount in step 3 is a field message, the step stays")
  void validationErrorInStepThree() throws Exception {
    Map<String, String> fields = withPartyAndConditions(residentialBeforeOccupant());
    fields.put("baseRent", "580,123");
    fields.put("householdSize", "zwei");

    assertThat(page(step(3, "next", fields)))
        .contains("Schritt 3 von 4")
        .contains("Der Betrag darf höchstens zwei Nachkommastellen haben.")
        .contains("Bitte eine ganze Zahl ab 0 eingeben.");
  }

  @Test
  @DisplayName("F-10: step 2 needs at least one party")
  void stepTwoNeedsParty() throws Exception {
    assertThat(page(step(2, "next", residentialBeforeOccupant())))
        .contains("Schritt 2 von 4", "Bitte mindestens eine Vertragspartei hinzufügen.");
  }

  @Test
  @DisplayName("BR-01: a unit of another property is rejected")
  void unitOfOtherProperty() throws Exception {
    Map<String, String> fields = residentialBeforeOccupant();
    fields.put("units[0].rentalUnitId", "8714");

    assertThat(page(step(1, "next", fields)))
        .contains("Schritt 1 von 4", "Die Einheit gehört nicht zur gewählten Liegenschaft.");
  }

  @Test
  @DisplayName("BR-09: household size 0 of a residential lease is a warning in the summary")
  void householdZeroWarning() throws Exception {
    Map<String, String> fields = withPartyAndConditions(residentialBeforeOccupant());
    fields.put("householdSize", "0");

    assertThat(page(step(3, "next", fields)))
        .contains("Schritt 4 von 4", "0 Personen im Haushalt erfasst");
  }

  @Test
  @DisplayName("F-10: a create with a missing party (tampered form) goes back to step 2")
  void createChecksAllSteps() throws Exception {
    Map<String, String> fields = withPartyAndConditions(residentialBeforeOccupant());
    fields.remove("parties[0].personId");
    fields.remove("parties[0].role");

    assertThat(page(step(4, "create", fields)))
        .contains("Schritt 2 von 4", "Bitte mindestens eine Vertragspartei hinzufügen.");
    assertThat(leaseCount()).isEqualTo(3);
  }

  @Test
  @DisplayName(
      "F-10: „Entwurf speichern“ stores a draft, the wizard continues it and creates the lease")
  void draftSavedAndContinued() throws Exception {
    Map<String, String> fields = residentialBeforeOccupant();
    MvcResult saved = mvc.perform(step(2, "saveDraft", fields)).andReturn();
    String location = saved.getResponse().getRedirectedUrl();
    assertThat(location).startsWith(NEW + "?draft=").endsWith("&step=2&propertyId=8701");
    long draftId =
        jdbc.queryForObject(
            "SELECT id FROM lease WHERE lease_number = 'V-2025-014' AND draft", Long.class);

    String continued =
        page(
            get(NEW)
                .param("draft", String.valueOf(draftId))
                .param("step", "2")
                .with(user("clerk").roles("CLERK")));
    assertThat(continued).contains("Schritt 2 von 4", "Entwurf <span>V-2025-014</span>");
    Matcher version = Pattern.compile("name=\"version\" value=\"(\\d+)\"").matcher(continued);
    assertThat(version.find()).isTrue();

    withPartyAndConditions(fields);
    fields.put("draftId", String.valueOf(draftId));
    fields.put("version", version.group(1));
    fields.put("leaseNumber", "V-2025-014");
    MvcResult created = mvc.perform(step(4, "create", fields)).andReturn();

    assertThat(created.getResponse().getRedirectedUrl())
        .isEqualTo("/leases/" + draftId + "/created");
    assertThat(jdbc.queryForObject("SELECT draft FROM lease WHERE id = ?", Boolean.class, draftId))
        .isFalse();
    assertThat(leaseCount()).isEqualTo(4);
  }

  @Test
  @DisplayName("F-10: an unknown or already active draft leads back to an empty wizard")
  void unknownDraft() throws Exception {
    MvcResult result =
        mvc.perform(get(NEW).param("draft", "8731").with(user("clerk").roles("CLERK"))).andReturn();
    assertThat(result.getResponse().getRedirectedUrl()).isEqualTo(NEW);
  }

  @Test
  @DisplayName("3.3.1: MANAGEMENT can't open or send the wizard (403)")
  void managementDenied() throws Exception {
    mvc.perform(get(NEW).with(user("boss").roles("MANAGEMENT"))).andExpect(status().isForbidden());
    mvc.perform(
            post(NEW).with(user("boss").roles("MANAGEMENT")).with(csrf()).param("action", "next"))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("3.5: a post without CSRF token is rejected")
  void csrfRequired() throws Exception {
    mvc.perform(post(NEW).with(user("clerk").roles("CLERK")).param("action", "next"))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName(
      "F-16, UC-04 7a: a conflict that only appears when creating leads back to step 1 with the unit marked")
  void conflictAtCreate() throws Exception {
    Map<String, String> fields = withPartyAndConditions(residentialBeforeOccupant());
    // another user books EG_L for the same months in the meantime
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, end_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (8739, 'V-2025-099', 'RESIDENTIAL', '2025-02-01',"
            + " '2025-05-31', FALSE)");
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from, valid_to)"
            + " VALUES (8739, 8711, 1, '2025-02-01', '2025-05-31')");

    assertThat(page(step(4, "create", fields)))
        .contains("Schritt 1 von 4", "Die Einheit ist im gewählten Zeitraum bereits belegt.")
        .contains("V-2025-099", "Belegung EG_L", "planned conflict");
    assertThat(leaseCount()).isEqualTo(4);
  }

  @Test
  @DisplayName(
      "BR-08, F-85: finishing a draft whose term is locked keeps the draft unchanged and the form usable")
  void draftFinishRejectedLeavesDraftUnchanged() throws Exception {
    Map<String, String> fields = residentialBeforeOccupant();
    mvc.perform(step(2, "saveDraft", fields)).andReturn();
    Map<String, Object> stored =
        jdbc.queryForMap("SELECT id, version FROM lease WHERE lease_number = 'V-2025-014'");
    when(lock.isLocked(eq(8701L), any(DateRange.class))).thenReturn(true);

    withPartyAndConditions(fields);
    fields.put("draftId", stored.get("id").toString());
    fields.put("version", stored.get("version").toString());
    String page = page(step(4, "create", fields));

    assertThat(page).contains("Schritt 4 von 4", "freigegebene Abrechnung gesperrt");
    assertThat(page).contains("name=\"version\" value=\"" + stored.get("version") + "\"");
    assertThat(jdbc.queryForMap("SELECT version, draft FROM lease WHERE id = ?", stored.get("id")))
        .containsEntry("version", stored.get("version"))
        .containsEntry("draft", true);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease_party WHERE lease_id = ?",
                Integer.class,
                stored.get("id")))
        .as("the draft was not overwritten")
        .isZero();
  }
}

package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.masterdata.PropertyService;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** The CSV import page (F-83, UC-13, T-27); each test is rolled back. */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + CsvImportPageTests.KEY)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class CsvImportPageTests {

  /** Test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final RequestPostProcessor ADMIN = user("admin1").roles("ADMIN");
  private static final String UPLOAD = "de.immomaster.admin.web.CsvImportController.upload";

  private static final String PROPERTIES =
      "liegenschaft_kuerzel;bezeichnung;strasse;plz;ort\n"
          + "IMP-PG;Haus Pappelgasse;Pappelgasse 3;42651;Solingen\n";
  private static final String UNITS =
      "liegenschaft_kuerzel;einheit_kuerzel;typ;lage;wohnflaeche_qm\n"
          + "IMP-PG;IMPPG1;Wohnung;EG;61,0\n"
          + "IMP-PG;IMPPG2;Wohnung;1. OG;62,0\n"
          + "IMP-PG;IMPPG3;Wohnung;2. OG;63,0\n";
  private static final String PERSONS =
      "personennr;anrede;vorname;nachname\nIMP-PG1;Frau;Ida;Pappel\n";
  private static final String LEASES =
      "vertragsnr;vertragsart;beginn;ende;kuendigungsfrist_monate;parteien;einheiten\n"
          + "IMP-PGV1;Wohnraum;01.01.2025;;3;IMP-PG1;IMPPG1\n";
  private static final String CONDITIONS =
      "vertragsnr;gueltig_ab;personen_haushalt;kaltmiete;zusatzmiete;vz_betriebskosten;"
          + "vz_heizkosten;vz_hausstrom_wasser\n"
          + "IMP-PGV1;01.01.2025;1;610,00;;160,00;85,00;\n";

  @Autowired MockMvc mvc;
  @Autowired PropertyService properties;
  @Autowired JdbcTemplate jdbc;

  private static MockMultipartFile file(String name, String fileName, String content) {
    return new MockMultipartFile(
        name, fileName, "text/csv", content.getBytes(StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("F-83: the dry run shows new, updated and unchanged records before the import")
  void showsChanges() throws Exception {
    mvc.perform(
            multipart("/admin/import/check")
                .file(file("properties", "liegenschaften.csv", PROPERTIES))
                .file(file("rentalUnits", "einheiten.csv", UNITS))
                .with(ADMIN)
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString(">neu</th>"),
                        containsString(">geändert</th>"),
                        containsString(">unverändert</th>"),
                        containsString("mit den Werten der Dateien überschrieben"),
                        containsString(">Importieren</button>"))));
  }

  @Test
  @DisplayName("T-27: missing living area in row 5 of einheiten.csv is shown, no import offered")
  void missingLivingArea() throws Exception {
    String units = UNITS + "IMP-PG;IMPPG4;Wohnung;DG;\n";

    mvc.perform(
            multipart("/admin/import/check")
                .file(file("properties", "liegenschaften.csv", PROPERTIES))
                .file(file("rentalUnits", "einheiten.csv", units))
                .with(ADMIN)
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("1 Fehler gefunden."),
                        containsString("<td>einheiten.csv</td>"),
                        containsString(">5</td>"),
                        containsString("<td>wohnflaeche_qm</td>"),
                        containsString("Pflichtfeld bei WOHNUNG"),
                        not(containsString(">Importieren</button>")))));
    assertThat(properties.findByCode("IMP-PG")).isEmpty();
  }

  @Test
  @DisplayName("F-83, UC-13: dry run, then import after confirmation; the upload is discarded")
  void checkThenImport() throws Exception {
    MockHttpSession session = new MockHttpSession();
    mvc.perform(
            multipart("/admin/import/check")
                .file(file("properties", "liegenschaften.csv", PROPERTIES))
                .file(file("rentalUnits", "einheiten.csv", UNITS))
                .file(file("persons", "personen.csv", PERSONS))
                .file(file("leases", "vertraege.csv", LEASES))
                .file(file("conditions", "konditionen.csv", CONDITIONS))
                .session(session)
                .with(ADMIN)
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Ergebnis der Prüfung"),
                        containsString("<td>vertraege.csv</td>"),
                        containsString(">Importieren</button>"),
                        containsString("data-confirm="))));
    assertThat(session.getAttribute(UPLOAD)).isNotNull();
    assertThat(properties.findByCode("IMP-PG")).isEmpty();

    mvc.perform(post("/admin/import").session(session).with(ADMIN).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Import abgeschlossen.")));

    assertThat(session.getAttribute(UPLOAD)).isNull();
    assertThat(properties.findByCode("IMP-PG")).isPresent();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease WHERE lease_number = 'IMP-PGV1'", Integer.class))
        .isOne();
  }

  @Test
  @DisplayName("BR-09: 0 persons in a flat is imported; dry run and result page show the warning")
  void emptyHouseholdWarning() throws Exception {
    String conditions = CONDITIONS.replace("IMP-PGV1;01.01.2025;1;", "IMP-PGV1;01.01.2025;0;");
    String warning = "Für den Wohnraummietvertrag sind 0 Personen im Haushalt erfasst.";
    MockHttpSession session = new MockHttpSession();
    mvc.perform(
            multipart("/admin/import/check")
                .file(file("properties", "liegenschaften.csv", PROPERTIES))
                .file(file("rentalUnits", "einheiten.csv", UNITS))
                .file(file("persons", "personen.csv", PERSONS))
                .file(file("leases", "vertraege.csv", LEASES))
                .file(file("conditions", "konditionen.csv", conditions))
                .session(session)
                .with(ADMIN)
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString(">Hinweise</h3>"),
                        containsString(warning),
                        containsString(">Importieren</button>"))));

    mvc.perform(post("/admin/import").session(session).with(ADMIN).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(allOf(containsString("Import abgeschlossen."), containsString(warning))));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease WHERE lease_number = 'IMP-PGV1'", Integer.class))
        .isOne();
  }

  @Test
  @DisplayName("F-83: after a too large upload the import page names the limit")
  void tooLargeMessage() throws Exception {
    mvc.perform(get("/admin/import").param("tooLarge", "file").with(ADMIN))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Die Datei ist zu groß (max. 1 MB pro Datei)."),
                        containsString("Dateien hochladen"))));
    mvc.perform(get("/admin/import").param("tooLarge", "request").with(ADMIN))
        .andExpect(content().string(containsString("(max. 10 MB je Upload)")));
    mvc.perform(get("/admin/import").param("tooLarge", "other").with(ADMIN))
        .andExpect(content().string(not(containsString("zu groß"))));
  }

  @Test
  @DisplayName("F-83: cancelling discards the checked upload; importing without one is refused")
  void cancel() throws Exception {
    MockHttpSession session = new MockHttpSession();
    session.setAttribute(UPLOAD, new Object());

    mvc.perform(post("/admin/import/cancel").session(session).with(ADMIN).with(csrf()))
        .andExpect(redirectedUrl("/admin/import"))
        .andExpect(flash().attribute("success", containsString("verworfen")));
    assertThat(Collections.list(session.getAttributeNames())).doesNotContain(UPLOAD);

    mvc.perform(post("/admin/import").session(session).with(ADMIN).with(csrf()))
        .andExpect(redirectedUrl("/admin/import"))
        .andExpect(flash().attribute("error", containsString("erneut hochladen")));
  }

  @Test
  @DisplayName("F-83: the import page is for administrators only (403 otherwise)")
  void adminOnly() throws Exception {
    mvc.perform(get("/admin/import").with(user("sb1").roles("CLERK")))
        .andExpect(status().isForbidden());
    mvc.perform(
            multipart("/admin/import/check")
                .file(file("persons", "personen.csv", PERSONS))
                .with(user("gf").roles("MANAGEMENT"))
                .with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(post("/admin/import").with(user("sb1").roles("CLERK")).with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(get("/admin/import").with(ADMIN))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("vertraege.csv")));
  }
}

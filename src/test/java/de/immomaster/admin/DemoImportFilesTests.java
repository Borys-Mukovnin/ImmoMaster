package de.immomaster.admin;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sample files in {@code demo/import/} (F-83, UC-13, T-27): the valid set imports, the faulty
 * set is rejected.
 */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + CsvImportPageTests.KEY)
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DemoImportFilesTests {

  @Autowired MockMvc mvc;

  private static MockMultipartHttpServletRequestBuilder upload(String folder) throws IOException {
    MockMultipartHttpServletRequestBuilder request = multipart("/admin/import/check");
    String[][] files = {
      {"properties", "liegenschaften.csv"},
      {"rentalUnits", "einheiten.csv"},
      {"persons", "personen.csv"},
      {"leases", "vertraege.csv"},
      {"conditions", "konditionen.csv"}
    };
    for (String[] file : files) {
      byte[] bytes = Files.readAllBytes(Path.of("demo/import", folder, file[1]));
      request.file(new MockMultipartFile(file[0], file[1], "text/csv", bytes));
    }
    return request;
  }

  @Test
  @DisplayName("F-83: the valid sample files pass the dry run and import completely")
  void validFilesImport() throws Exception {
    MockHttpSession session = new MockHttpSession();
    mvc.perform(upload("gueltig").session(session).with(user("admin1").roles("ADMIN")).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString(">Importieren</button>"),
                        not(containsString("Fehler gefunden")))));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/admin/import")
                .session(session)
                .with(SecurityMockMvcRequestPostProcessors.user("admin1").roles("ADMIN"))
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Import abgeschlossen.")));
  }

  @Test
  @DisplayName("T-27: the faulty sample files list file, row, column and cause; nothing is offered")
  void faultyFilesAreRejected() throws Exception {
    mvc.perform(upload("fehlerhaft").with(user("admin1").roles("ADMIN")).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("14 Fehler gefunden."),
                        containsString("Pflichtfeld bei WOHNUNG"),
                        containsString("Unbekannter Typ"),
                        not(containsString(">Importieren</button>")))));
  }
}

package de.immomaster.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementDeadlineService;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-45: settlement letters of a released period, wizard step 6 (UC-10). Results, leases and persons
 * come from {@code settlement/letters.sql}; cost data and the property (encrypted IBAN) are mocked.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/settlement/letters.sql")
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class SettlementLettersTests {

  private static final RequestPostProcessor CLERK = user("sb1").roles("CLERK");
  private static final RequestPostProcessor ADMIN = user("chef").roles("ADMIN");
  private static final RequestPostProcessor MANAGEMENT = user("gf").roles("MANAGEMENT");
  private static final long PROPERTY = 9901;
  private static final long LEAP_PROPERTY = 9902;
  private static final long PERIOD = 9981;
  private static final long LEAP_PERIOD = 9982;
  private static final long MIETER4 = 9931;
  private static final long MIETER15 = 9932;
  private static final long MIETER10 = 9933;
  private static final long MIETER20 = 9934;
  private static final String IBAN = "DE02120300000000202051";

  /** The 17 cost items of the reference letter (T-13); with heating and CO2 there are 19. */
  private static final List<String> ITEMS =
      List.of(
          "Grundsteuer",
          "Wasserversorgung",
          "Entwässerung",
          "Heizung Wartung",
          "Warmwasser Wartung",
          "Verbundene Anlagen",
          "Aufzug",
          "Straßenreinigung",
          "Müllbeseitigung",
          "Gebäudereinigung",
          "Gartenpflege",
          "Beleuchtung",
          "Schornsteinreinigung",
          "Sach- und Haftpflichtversicherung",
          "Hauswart",
          "Gemeinschaftsantenne",
          "Wascheinrichtungen");

  @TempDir static Path volume;

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    registry.add("immomaster.document.storage-root", () -> volume.toString());
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;
  @Autowired ApplicationEvents events;

  @MockitoBean CostService costs;
  @MockitoBean PropertyService properties;
  @MockitoBean SettlementDeadlineService deadlines;

  @BeforeEach
  void setUp() {
    property(PROPERTY, "Fachinformatikerstraße 31", "Fachinformatikerstraße", "31", IBAN);
    property(LEAP_PROPERTY, "Schaltjahrhaus", "Teststraße", "99", IBAN);
    List<CostItemSummary> items = new ArrayList<>();
    IntStream.rangeClosed(1, 17)
        .forEach(n ->
            items.add(
                new CostItemSummary(
                    9950 + n,
                    PROPERTY,
                    2025,
                    n,
                    ITEMS.get(n - 1),
                    n,
                    true,
                    false,
                    ITEMS.get(n - 1),
                    n <= 3 ? "Öffentliche Lasten und Wasser" : null,
                    null,
                    null,
                    n == 2 ? "MSE" : "NHN",
                    n == 2 ? "Mischschlüssel Fläche/Personen" : "Wohnfläche",
                    n == 2 ? AllocationMethod.MSE : AllocationMethod.NHN,
                    BigDecimal.ONE,
                    1,
                    Money.of("500.00"))));
    when(costs.costItems(PROPERTY, 2025)).thenReturn(items);
    when(costs.heatingCostSplit(PROPERTY, 2025))
        .thenReturn(
            Optional.of(
                HeatingCostSplit.of(
                    PROPERTY,
                    2025,
                    Money.of("2000.00"),
                    Money.of("689.53"),
                    BigDecimal.valueOf(70),
                    AllocationMethod.NHN)));
    when(costs.co2CostSplit(PROPERTY, 2025))
        .thenReturn(
            Optional.of(
                Co2CostSplit.of(
                    PROPERTY,
                    2025,
                    Money.of("200.00"),
                    new BigDecimal("4500"),
                    new BigDecimal("28.4"),
                    BigDecimal.valueOf(40))));
    when(costs.costItems(LEAP_PROPERTY, 2028))
        .thenReturn(
            List.of(
                new CostItemSummary(
                    9968,
                    LEAP_PROPERTY,
                    2028,
                    1,
                    "Grundsteuer",
                    1,
                    true,
                    false,
                    "Grundsteuer",
                    null,
                    null,
                    null,
                    "NHN",
                    "Wohnfläche",
                    AllocationMethod.NHN,
                    BigDecimal.ONE,
                    1,
                    Money.of("500.00"))));
    when(deadlines.deadlines(anyLong(), org.mockito.ArgumentMatchers.any())).thenReturn(List.of());
  }

  private void property(long id, String name, String street, String number, String iban) {
    PropertyData data =
        new PropertyData(
            "L-" + id,
            name,
            street,
            number,
            "42651",
            "Solingen",
            "Muster Immobilien GmbH",
            "Hausverwaltung Muster, Musterweg 1, 42651 Solingen",
            "Sabine Muster",
            iban,
            iban == null ? null : "GENODEF1S08",
            "Testbank",
            null,
            null,
            BigDecimal.valueOf(70),
            null);
    when(properties.findDetails(id))
        .thenReturn(Optional.of(new PropertyDetails(id, data, true, 0)));
    when(properties.findById(id))
        .thenReturn(
            Optional.of(
                new PropertySummary(
                    id, name, new Address(street, number, "42651", "Solingen"), true)));
  }

  private void createAll(long period) throws Exception {
    mvc.perform(post("/settlements/{id}/letters", period).with(CLERK).with(csrf()))
        .andExpect(status().is3xxRedirection())
        .andExpect(flash().attributeExists("success"));
    entityManager.flush();
    entityManager.clear();
  }

  private String letterText(long period, long lease) throws Exception {
    return letterLines(period, lease).replaceAll("\\s+", " ");
  }

  /** The text of the letter, one line of the PDF per line. */
  private String letterLines(long period, long lease) throws Exception {
    byte[] pdf =
        mvc.perform(get("/settlements/{id}/letters/{lease}.pdf", period, lease).with(CLERK))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    try (var document = Loader.loadPDF(pdf)) {
      assertThat(document.getNumberOfPages()).isGreaterThanOrEqualTo(2);
      return new PDFTextStripper().getText(document).replace("\r\n", "\n");
    }
  }

  @Test
  @DisplayName(
      "T-13: letter of Mieter4 with subject, salutation, facts, credit and all 19 positions")
  void referenceLetterMieter4() throws Exception {
    createAll(PERIOD);

    String text = letterText(PERIOD, MIETER4);

    assertThat(text)
        .contains(
            "Betriebskostenabrechnung 2025 – Fachinformatikerstraße 31, EG_R",
            "Sehr geehrter Herr Mieter4,",
            "Hausverwaltung Muster, Musterweg 1, 42651 Solingen",
            "EG_R (79 m²)",
            "01.01.–31.12.2025 (365 Tage)",
            "2.411,12 €",
            "2.760,00 €",
            "Guthaben 348,88 €",
            "Wir überweisen Ihnen den Betrag",
            "V-2024-004",
            "Sabine Muster",
            "Ihr Anteil in 365 von 365 Tagen",
            "Öffentliche Lasten und Wasser",
            "Grundkosten (30 %)",
            "Verbrauchskosten (70 %)",
            "CO2 Grundanteil (30 %)",
            "CO2 Verbrauchsanteil (70 %)",
            "Erläuterung der Schlüssel",
            "Mischschlüssel Fläche/Personen: Je angefangene 15 m² eine Einheit plus Personen im"
                + " Haushalt, × Nutzungstage",
            "Wärmeverbrauchszähler",
            "Heizkostenabrechnung",
            "Heizkosten gesamt 2.689,53 €",
            "Anteil Vermieter (40 %) 80,00 €",
            "Anteil Mieter (60 %) 120,00 €")
        .doesNotContain("{", "}", "Personen: Mischschlüssel");
    assertThat(ITEMS).allSatisfy(item -> assertThat(text).contains(item));
  }

  @Test
  @DisplayName(
      "E-19: a changed key name and description appear in a newly created letter; the existing"
          + " letter keeps its text (F-46)")
  void keyTextsFromMaintainedKeys() throws Exception {
    createAll(PERIOD);
    String before = letterText(PERIOD, MIETER4);
    assertThat(before)
        .contains(
            "Wohnfläche: Umlage nach Wohnfläche × Nutzungstage",
            "Wärmeverbrauchszähler: Umlage nach Verbrauchseinheiten laut Messdienst");

    jdbc.update(
        "UPDATE allocation_key SET name = 'Mischschlüssel neu', description = 'Neue Erklärung"
            + " Mischschlüssel' WHERE code = 'MSE'");
    jdbc.update(
        "UPDATE allocation_key SET description = 'Neue Erklärung Wärmezähler' WHERE code = 'WVZ'");
    jdbc.update(
        "UPDATE allocation_key SET description = 'Neue Erklärung Wohnfläche' WHERE code = 'NHN'");
    entityManager.flush();
    entityManager.clear();

    // the stored letter is frozen at its creation
    assertThat(letterText(PERIOD, MIETER4)).isEqualTo(before);

    // after a reopen and a new release the new letter shows the new texts
    jdbc.update("UPDATE settlement_period SET release_number = 2 WHERE id = ?", PERIOD);
    jdbc.update(
        "UPDATE party_settlement SET pdf_path = NULL, letter_version = NULL"
            + " WHERE settlement_period_id = ?",
        PERIOD);
    entityManager.flush();
    entityManager.clear();
    mvc.perform(post("/settlements/{id}/letters/{lease}", PERIOD, MIETER4).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("success", "Schreiben erstellt."));
    entityManager.flush();
    entityManager.clear();

    assertThat(letterText(PERIOD, MIETER4))
        .contains(
            "Mischschlüssel neu: Neue Erklärung Mischschlüssel",
            // cost items and the heating/CO2 base key (NHN here)
            "Wohnfläche: Neue Erklärung Wohnfläche",
            // heating/CO2 consumption part
            "Wärmeverbrauchszähler: Neue Erklärung Wärmezähler")
        .doesNotContain("Umlage nach Wohnfläche × Nutzungstage");
  }

  @Test
  @DisplayName("R-09, F-45: the letter shows the CO2 split of the calculation, not changed tiers")
  void co2SplitOfTheCalculation() throws Exception {
    // calculated with 15 % for the landlord; the mocked costs now answer 40 %, as after F-84
    jdbc.update(
        "UPDATE settlement_period SET co2_split_recorded = TRUE, co2_amount = 200,"
            + " co2_emissions_kg = 1000, co2_specific_emissions = 20,"
            + " co2_landlord_share_percent = 15 WHERE id = ?",
        PERIOD);
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER4))
        .contains(
            "Anteil Vermieter (15 %) 30,00 €",
            "Anteil Mieter (85 %) 170,00 €",
            // the totals of the CO2 lines: 170 € × 30 % and × 70 %
            "CO2 Grundanteil (30 %) NHN 51,00 €",
            "CO2 Verbrauchsanteil (70 %) WVZ 119,00 €")
        .doesNotContain("Anteil Vermieter (40 %)", "Anteil Mieter (60 %)");
  }

  @Test
  @DisplayName("E-07, F-45: a stored split of 0 € (wood pellets) still shows the CO2 statement")
  void zeroCo2Split() throws Exception {
    jdbc.update(
        "UPDATE settlement_period SET co2_split_recorded = TRUE, co2_amount = 0,"
            + " co2_emissions_kg = 0, co2_specific_emissions = 0,"
            + " co2_landlord_share_percent = 0 WHERE id = ?",
        PERIOD);
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER15))
        .contains("CO2-Kosten gesamt 0,00 €", "Anteil Vermieter (0 %) 0,00 €");
  }

  @Test
  @DisplayName("R-09, F-45: no CO2 statement if the period was calculated without CO2 costs")
  void noCo2StatementWithoutCo2Costs() throws Exception {
    jdbc.update("UPDATE settlement_period SET co2_split_recorded = TRUE WHERE id = ?", PERIOD);
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER15)).doesNotContain("Anteil Vermieter", "CO2-Kosten");
  }

  @Test
  @DisplayName(
      "R-07, F-45, F-46: the letter shows the heating split of the calculation, not changed"
          + " property settings")
  void heatingSplitOfTheCalculation() throws Exception {
    // calculated with v = 50 % and base key AGT; the mocked costs now answer 70 % and NHN
    jdbc.update(
        "UPDATE settlement_period SET heating_split_recorded = TRUE, heating_fuel_costs = 2000,"
            + " heating_ancillary_costs = 689.53, heating_consumption_share = 50,"
            + " heating_base_cost_key = 'AGT' WHERE id = ?",
        PERIOD);
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER4))
        .contains(
            "Heizkosten gesamt 2.689,53 €",
            "davon Grundkosten (50 %, Schlüssel AGT) 1.344,77 €",
            "davon Verbrauchskosten (50 %, Schlüssel WVZ) 1.344,77 €",
            // the CO2 lines use the same v
            "CO2 Verbrauchsanteil (50 %)")
        .doesNotContain("Verbrauchskosten (70 %", "Schlüssel NHN)", "CO2 Verbrauchsanteil (70 %)");
  }

  @Test
  @DisplayName(
      "R-07, F-45: no heating statement if the period was calculated without heating costs")
  void noHeatingStatementWithoutHeatingCosts() throws Exception {
    jdbc.update("UPDATE settlement_period SET heating_split_recorded = TRUE WHERE id = ?", PERIOD);
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER15)).doesNotContain("Heizkosten gesamt");
  }

  @Test
  @DisplayName(
      "R-07, F-45: a period calculated before the split was stored reads the heating split live")
  void heatingSplitOfOlderPeriodsLive() throws Exception {
    createAll(PERIOD); // letters.sql leaves heating_split_recorded FALSE

    assertThat(letterText(PERIOD, MIETER4))
        .contains("davon Verbrauchskosten (70 %, Schlüssel WVZ)", "Schlüssel NHN)");
  }

  @Test
  @DisplayName("E-19: a key without description falls back to the fixed text of its method")
  void keyTextFallback() throws Exception {
    jdbc.update("UPDATE allocation_key SET description = NULL WHERE code IN ('MSE', 'NHN')");
    jdbc.update("UPDATE allocation_key SET description = '   ' WHERE code = 'WVZ'");
    entityManager.flush();
    entityManager.clear();

    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER4))
        .contains(
            "Mischschlüssel Fläche/Personen: (Fläche ÷ 15, aufgerundet, + Personen) × Tage",
            "Wohnfläche: Wohn- bzw. Nutzfläche × Anteil × Tage der Nutzung",
            "Wärmeverbrauchszähler: gemessener Verbrauch laut Wärmeverbrauchszähler");
  }

  @Test
  @DisplayName("T-13: Mieter15 gets the usage period 01.08.–31.12.2025 (153 days) automatically")
  void referenceLetterMieter15() throws Exception {
    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER15))
        .contains(
            "Sehr geehrter Herr Mieter15,",
            "Betriebskostenabrechnung 2025 – Fachinformatikerstraße 31, EG_L",
            "01.08.–31.12.2025 (153 Tage)",
            "Ihr Anteil in 153 von 365 Tagen",
            "Guthaben 203,05 €");
  }

  @Test
  @DisplayName("T-14: an amount due names 100,00 € with IBAN and BIC of the rent account")
  void amountDue() throws Exception {
    createAll(PERIOD);

    assertThat(letterText(PERIOD, MIETER10))
        .contains(
            "Sehr geehrte Frau Mieter10,",
            "Nachzahlung 100,00 €",
            "IBAN DE02 1203 0000 0000 2020 51",
            "BIC GENODEF1S08",
            "Vertragsnummer V-2024-010");
  }

  @Test
  @DisplayName("T-14: without a bank account the batch run stops with a German message")
  void amountDueWithoutBankAccount() throws Exception {
    property(PROPERTY, "Fachinformatikerstraße 31", "Fachinformatikerstraße", "31", null);

    mvc.perform(post("/settlements/{id}/letters", PERIOD).with(CLERK).with(csrf()))
        .andExpect(
            flash()
                .attribute(
                    "error", containsString("keine vollständige Bankverbindung des Mietkontos")));
  }

  @Test
  @DisplayName("T-29: in a leap year the column title reads \"Ihr Anteil in 366 von 366 Tagen\"")
  void leapYear() throws Exception {
    createAll(LEAP_PERIOD);

    assertThat(letterText(LEAP_PERIOD, MIETER20))
        .contains("Ihr Anteil in 366 von 366 Tagen", "01.01.–31.12.2028 (366 Tage)");
  }

  @Test
  @DisplayName("F-84: line breaks of intro, result text and closing are kept in the letter")
  void multiLineTexts() throws Exception {
    jdbc.update(
        "UPDATE text_block SET content = ? WHERE block_key = 'settlement.letter.intro'",
        "Einleitung Zeile eins.\nEinleitung Zeile zwei für {Zeitraum}.");
    jdbc.update(
        "UPDATE text_block SET content = ? WHERE block_key = 'settlement.letter.result-credit'",
        "Guthaben Zeile eins: {Betrag}.\r\nGuthaben Zeile zwei.");
    jdbc.update(
        "UPDATE text_block SET content = ? WHERE block_key = 'settlement.letter.closing'",
        "Schluss Zeile eins.\nSchluss Zeile zwei.");
    createAll(PERIOD);

    assertThat(letterLines(PERIOD, MIETER4))
        .contains(
            "Sehr geehrter Herr Mieter4,\nEinleitung Zeile eins.\nEinleitung Zeile zwei für"
                + " 01.01.–31.12.2025.",
            "Guthaben Zeile eins: 348,88 €.\nGuthaben Zeile zwei.",
            "Schluss Zeile eins.\nSchluss Zeile zwei.");
  }

  @Test
  @DisplayName("F-45: a letter whose stored file is gone answers 404 instead of an error page")
  void missingFile() throws Exception {
    createAll(PERIOD);
    String path =
        jdbc.queryForObject("SELECT pdf_path FROM party_settlement WHERE id = 9971", String.class);
    java.nio.file.Files.delete(volume.resolve(path));

    mvc.perform(get("/settlements/{id}/letters/{lease}.pdf", PERIOD, MIETER4).with(CLERK))
        .andExpect(status().isNotFound());
    mvc.perform(get("/settlements/{id}/letters.zip", PERIOD).with(CLERK))
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("F-46: letters carry the release number, are kept, and a new release gets version 2")
  void versions() throws Exception {
    createAll(PERIOD);
    String firstPath =
        jdbc.queryForObject("SELECT pdf_path FROM party_settlement WHERE id = 9971", String.class);
    assertThat(
            jdbc.queryForObject(
                "SELECT letter_version FROM party_settlement WHERE id = 9971", Integer.class))
        .isEqualTo(1);
    assertThat(firstPath).startsWith("settlement/9981/9931/").doesNotContain("Mieter");

    // a second batch run creates nothing: a letter is never overwritten
    mvc.perform(post("/settlements/{id}/letters", PERIOD).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("success", "Alle Schreiben sind bereits erstellt."));

    // reopened, recalculated and released again (release No. 2): the reopen deletes the party
    // results, so the recalculated ones carry no letter yet; the version-1 file stays in the volume
    jdbc.update("UPDATE settlement_period SET release_number = 2 WHERE id = ?", PERIOD);
    jdbc.update(
        "UPDATE party_settlement SET pdf_path = NULL, letter_version = NULL"
            + " WHERE settlement_period_id = ?",
        PERIOD);
    entityManager.flush();
    entityManager.clear();
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(content().string(containsString("noch nicht erstellt")));
    mvc.perform(post("/settlements/{id}/letters/{lease}", PERIOD, MIETER4).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("success", "Schreiben erstellt."));
    entityManager.flush();
    entityManager.clear();

    String secondPath =
        jdbc.queryForObject("SELECT pdf_path FROM party_settlement WHERE id = 9971", String.class);
    assertThat(secondPath).isNotEqualTo(firstPath);
    assertThat(volume.resolve(firstPath)).exists();
    assertThat(letterText(PERIOD, MIETER4)).contains("Version 2");
  }

  @Test
  @DisplayName(
      "F-45: step 6 lists the parties; the batch run creates all letters, ZIP has them all")
  void batchAndZip() throws Exception {
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Betriebskostenabrechnung 2025 – Schreiben"),
                        containsString("aria-current=\"step\">6 Schreiben"),
                        containsString("Herr Max Mieter4"),
                        containsString("V-2024-004"),
                        containsString("noch nicht erstellt"),
                        containsString("Nachzahlung 100,00 €"),
                        containsString("Alle Schreiben erstellen (3)"))));

    createAll(PERIOD);

    assertThat(zipNames(CLERK))
        .containsExactly(
            "Betriebskostenabrechnung 2025 V-2024-004 V1.pdf",
            "Betriebskostenabrechnung 2025 V-2025-015 V1.pdf",
            "Betriebskostenabrechnung 2025 V-2024-010 V1.pdf");
  }

  private List<String> zipNames(RequestPostProcessor who) throws Exception {
    byte[] zip =
        mvc.perform(get("/settlements/{id}/letters.zip", PERIOD).with(who))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    List<String> names = new ArrayList<>();
    try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
        names.add(e.getName());
      }
    }
    return names;
  }

  private void anonymizeLeases(long... leaseIds) {
    for (long id : leaseIds) {
      jdbc.update("UPDATE lease SET anonymized_on = '2028-06-01' WHERE id = ?", id);
    }
    entityManager.clear();
  }

  private ResultActions letterOfMieter4(RequestPostProcessor who) throws Exception {
    return mvc.perform(get("/settlements/{id}/letters/{lease}.pdf", PERIOD, MIETER4).with(who));
  }

  @Test
  @DisplayName("F-82, 3.7: the letter of an anonymized lease is an archive for administrators only")
  void archivedLetterOnlyForAdmins() throws Exception {
    createAll(PERIOD);
    entityManager.flush();
    anonymizeLeases(MIETER4);

    for (RequestPostProcessor who : List.of(CLERK, MANAGEMENT)) {
      letterOfMieter4(who).andExpect(status().isForbidden());
      assertThat(zipNames(who))
          .containsExactly(
              "Betriebskostenabrechnung 2025 V-2025-015 V1.pdf",
              "Betriebskostenabrechnung 2025 V-2024-010 V1.pdf");
      mvc.perform(get("/settlements/{id}/letters", PERIOD).with(who))
          .andExpect(
              content()
                  .string(
                      allOf(
                          containsString("Version 1, im Archiv (nur Administrator)"),
                          containsString("letters/" + MIETER15 + ".pdf"),
                          not(containsString("letters/" + MIETER4 + ".pdf")))));
    }

    letterOfMieter4(ADMIN).andExpect(status().isOk());
    assertThat(zipNames(ADMIN)).hasSize(3);
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(ADMIN))
        .andExpect(content().string(containsString("letters/" + MIETER4 + ".pdf")));
  }

  @Test
  @DisplayName("F-82, 3.7: one anonymized tenant of a shared lease is enough to lock the letter")
  void archivedLetterOfSharedLease() throws Exception {
    long gone =
        jdbc.queryForObject(
            "INSERT INTO person (last_name) VALUES ('Mieter4b') RETURNING id", Long.class);
    long leftBefore =
        jdbc.queryForObject(
            "INSERT INTO person (last_name, anonymized_on) VALUES ('Anonym', '2028-06-01')"
                + " RETURNING id",
            Long.class);
    String party =
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from, valid_to)"
            + " VALUES (?, ?, 'CO_TENANT', '2024-01-01', CAST(? AS DATE))";
    jdbc.update(party, MIETER4, gone, null);
    jdbc.update(party, MIETER15, leftBefore, "2024-12-31");
    createAll(PERIOD);
    entityManager.flush();
    letterOfMieter4(CLERK).andExpect(status().isOk());

    jdbc.update("UPDATE person SET anonymized_on = '2028-06-01' WHERE id = ?", gone);
    entityManager.clear();

    letterOfMieter4(CLERK).andExpect(status().isForbidden());
    letterOfMieter4(ADMIN).andExpect(status().isOk());
    assertThat(zipNames(CLERK))
        .as("who left before the usage period is not named in the letter of Mieter15")
        .containsExactly(
            "Betriebskostenabrechnung 2025 V-2025-015 V1.pdf",
            "Betriebskostenabrechnung 2025 V-2024-010 V1.pdf");
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(content().string(containsString("Nur Administratoren können sie")));
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(ADMIN))
        .andExpect(content().string(not(containsString("Nur Administratoren können sie"))));
  }

  @Test
  @DisplayName("F-82, 3.7: if all leases are anonymized, only administrators get the ZIP")
  void archivedPeriod() throws Exception {
    createAll(PERIOD);
    entityManager.flush();
    anonymizeLeases(MIETER4, MIETER15, MIETER10);

    mvc.perform(get("/settlements/{id}/letters.zip", PERIOD).with(CLERK))
        .andExpect(status().isForbidden());
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(content().string(not(containsString("Alle Schreiben (ZIP)"))));
    assertThat(zipNames(ADMIN)).hasSize(3);
  }

  @Test
  @DisplayName("F-45, 3.3.1: management downloads existing letters but cannot create them")
  void managementReadOnly() throws Exception {
    mvc.perform(post("/settlements/{id}/letters", PERIOD).with(MANAGEMENT).with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/settlements/{id}/letters/{lease}", PERIOD, MIETER4)
                .with(MANAGEMENT)
                .with(csrf()))
        .andExpect(status().isForbidden());
    mvc.perform(get("/settlements/{id}/letters/{lease}.pdf", PERIOD, MIETER4).with(MANAGEMENT))
        .andExpect(status().isNotFound());

    createAll(PERIOD);

    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(MANAGEMENT))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Version 1"),
                        containsString("Alle Schreiben (ZIP)"),
                        not(containsString(">Erstellen<")),
                        not(containsString("Alle Schreiben erstellen")))));
    mvc.perform(get("/settlements/{id}/letters/{lease}.pdf", PERIOD, MIETER4).with(MANAGEMENT))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("F-45: letters exist only after the release")
  void notReleased() throws Exception {
    jdbc.update("UPDATE settlement_period SET status = 'CALCULATED' WHERE id = ?", LEAP_PERIOD);
    entityManager.flush();
    entityManager.clear();

    mvc.perform(get("/settlements/{id}/letters", LEAP_PERIOD).with(CLERK))
        .andExpect(content().string(containsString("erst nach der Freigabe")));
    mvc.perform(post("/settlements/{id}/letters", LEAP_PERIOD).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("error", containsString("erst nach der Freigabe")));
  }

  @Test
  @DisplayName("F-81: creating and downloading letters is logged with user and period")
  void audited() throws Exception {
    createAll(PERIOD);
    letterText(PERIOD, MIETER4);

    assertThat(events.stream(AuditEvent.class).map(AuditEvent::action))
        .containsExactly("SETTLEMENT_LETTERS_CREATED", "EXPORT_CREATED");
    assertThat(events.stream(AuditEvent.class))
        .allSatisfy(e -> {
          assertThat(e.objectId()).isEqualTo(Long.toString(PERIOD));
          assertThat(e.actor()).isEqualTo("sb1");
        });
  }

  @Test
  @DisplayName("UC-10: step 5 links to step 6 once the period is released")
  void releasePageLinksToLetters() throws Exception {
    when(costs.costItems(anyLong(), anyInt())).thenReturn(List.of());
    mvc.perform(get("/settlements/{id}/release", PERIOD).with(CLERK))
        .andExpect(
            content()
                .string(
                    containsString(
                        "href=\"/settlements/" + PERIOD + "/letters\">Weiter zu den Schreiben ›")));
  }

  private long version(long period) {
    entityManager.flush();
    entityManager.clear();
    return jdbc.queryForObject(
        "SELECT version FROM settlement_period WHERE id = ?", Long.class, period);
  }

  private String periodStatus(long period) {
    return jdbc.queryForObject(
        "SELECT status FROM settlement_period WHERE id = ?", String.class, period);
  }

  private void markSent(long period, RequestPostProcessor who, String flashKey, String message)
      throws Exception {
    mvc.perform(
            post("/settlements/{id}/letters/sent", period)
                .param("version", Long.toString(version(period)))
                .with(who)
                .with(csrf()))
        .andExpect(status().is3xxRedirection())
        .andExpect(flash().attribute(flashKey, containsString(message)));
    entityManager.flush();
    entityManager.clear();
  }

  @Test
  @DisplayName(
      "F-40: with all letters created the period is closed as sent; letters stay downloadable")
  void closeWhenAllLettersExist() throws Exception {
    createAll(PERIOD);
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(content().string(containsString("Als versendet abschließen")));

    markSent(PERIOD, CLERK, "success", "Abrechnung abgeschlossen");

    assertThat(periodStatus(PERIOD)).isEqualTo("CLOSED");
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Abgeschlossen."),
                        containsString("Alle Schreiben (ZIP)"),
                        not(containsString("Als versendet abschließen")),
                        not(containsString("Alle Schreiben erstellen")))));
    assertThat(letterText(PERIOD, MIETER4)).contains("Mieter4");
    mvc.perform(get("/settlements/{id}/letters.zip", PERIOD).with(CLERK))
        .andExpect(status().isOk());

    // the period list shows the new status
    PropertySummary property = properties.findById(PROPERTY).orElseThrow();
    when(properties.findAll()).thenReturn(List.of(property));
    mvc.perform(get("/settlements").param("property", Long.toString(PROPERTY)).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Abgeschlossen")));
  }

  @Test
  @DisplayName("F-40: a closed period gets no new letters")
  void closedPeriodGetsNoNewLetters() throws Exception {
    createAll(LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "success", "Abrechnung abgeschlossen");
    jdbc.update(
        "UPDATE party_settlement SET pdf_path = NULL, letter_version = NULL WHERE id = 9974");
    entityManager.flush();
    entityManager.clear();

    mvc.perform(post("/settlements/{id}/letters", LEAP_PERIOD).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("error", containsString("keine neuen Schreiben")));
    mvc.perform(
            post("/settlements/{id}/letters/{lease}", LEAP_PERIOD, MIETER20)
                .with(CLERK)
                .with(csrf()))
        .andExpect(flash().attribute("error", containsString("keine neuen Schreiben")));
    mvc.perform(get("/settlements/{id}/letters", LEAP_PERIOD).with(CLERK))
        .andExpect(content().string(not(containsString(">Erstellen</button>"))));
  }

  @Test
  @DisplayName("F-40: closing is refused while a party has no letter, naming the missing leases")
  void closeRefusedWithMissingLetters() throws Exception {
    mvc.perform(post("/settlements/{id}/letters/{lease}", PERIOD, MIETER4).with(CLERK).with(csrf()))
        .andExpect(flash().attribute("success", "Schreiben erstellt."));
    mvc.perform(get("/settlements/{id}/letters", PERIOD).with(CLERK))
        .andExpect(content().string(not(containsString("Als versendet abschließen"))));

    markSent(PERIOD, CLERK, "error", "Es fehlen: V-2025-015, V-2024-010.");
    assertThat(periodStatus(PERIOD)).isEqualTo("RELEASED");
  }

  @Test
  @DisplayName("F-40: only a released period can be closed, not an open, calculated or closed one")
  void closeRefusedForOtherStatus() throws Exception {
    jdbc.update("UPDATE settlement_period SET status = 'OPEN' WHERE id = ?", LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "error", "Status: „Offen“");
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("OPEN");

    jdbc.update("UPDATE settlement_period SET status = 'CALCULATED' WHERE id = ?", LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "error", "Status: „Berechnet“");
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("CALCULATED");

    jdbc.update("UPDATE settlement_period SET status = 'RELEASED' WHERE id = ?", LEAP_PERIOD);
    createAll(LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "success", "Abrechnung abgeschlossen");
    markSent(LEAP_PERIOD, CLERK, "error", "Status: „Abgeschlossen“");
  }

  @Test
  @DisplayName("F-40, 3.3.1: management sees no close button and gets 403 on POST")
  void managementCannotClose() throws Exception {
    createAll(LEAP_PERIOD);
    mvc.perform(get("/settlements/{id}/letters", LEAP_PERIOD).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Als versendet abschließen"))));
    mvc.perform(
            post("/settlements/{id}/letters/sent", LEAP_PERIOD)
                .param("version", Long.toString(version(LEAP_PERIOD)))
                .with(MANAGEMENT)
                .with(csrf()))
        .andExpect(status().isForbidden());
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("RELEASED");
  }

  @Test
  @DisplayName("F-40, F-85: closing with a stale version shows the common hint, changes nothing")
  void closeWithStaleVersion() throws Exception {
    createAll(LEAP_PERIOD);
    long stale = version(LEAP_PERIOD) - 1;
    mvc.perform(
            post("/settlements/{id}/letters/sent", LEAP_PERIOD)
                .param("version", Long.toString(stale))
                .with(CLERK)
                .with(csrf()))
        .andExpect(flash().attribute("error", containsString("inzwischen geändert")));
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("RELEASED");
  }

  @Test
  @DisplayName("F-40, F-81: closing the period is logged with user, period and release number")
  void closeAudited() throws Exception {
    createAll(LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "success", "Abrechnung abgeschlossen");

    assertThat(events.stream(AuditEvent.class))
        .filteredOn(e -> e.action().equals("SETTLEMENT_CLOSED"))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.objectType()).isEqualTo("SettlementPeriod");
          assertThat(e.objectId()).isEqualTo(Long.toString(LEAP_PERIOD));
          assertThat(e.actor()).isEqualTo("sb1");
          assertThat(e.details())
              .containsEntry("releaseNumber", "1")
              .containsEntry("propertyId", Long.toString(LEAP_PROPERTY))
              .containsEntry("year", "2028");
        });
  }

  @Test
  @DisplayName(
      "F-40, F-46: an administrator reopens a closed period; after a new release it closes again")
  void reopenClosedAndCloseAgain() throws Exception {
    createAll(LEAP_PERIOD);
    markSent(LEAP_PERIOD, CLERK, "success", "Abrechnung abgeschlossen");

    mvc.perform(
            post("/settlements/{id}/reopen", LEAP_PERIOD)
                .param("reason", "Beleg nachgereicht")
                .param("version", Long.toString(version(LEAP_PERIOD)))
                .with(user("admin").roles("ADMIN"))
                .with(csrf()))
        .andExpect(flash().attributeExists("success"));
    entityManager.flush();
    entityManager.clear();
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("OPEN");

    // the reopen discarded the party results together with their letter references
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM party_settlement WHERE settlement_period_id = ?",
                Integer.class,
                LEAP_PERIOD))
        .isZero();

    // recalculated and released again (release No. 2), as in the versions test
    jdbc.update(
        "UPDATE settlement_period SET status = 'RELEASED', release_number = 2 WHERE id = ?",
        LEAP_PERIOD);
    jdbc.update(
        "INSERT INTO party_settlement (id, settlement_period_id, lease_id, usage_from, usage_to,"
            + " usage_days, cost_share, prepayment_paid, prepayment_due, balance)"
            + " OVERRIDING SYSTEM VALUE VALUES (9975, 9982, 9934, '2028-01-01', '2028-12-31', 366,"
            + " 500.00, 600.00, 600.00, 100.00)");
    entityManager.flush();
    entityManager.clear();
    markSent(LEAP_PERIOD, CLERK, "error", "Es fehlen: V-2028-020");

    createAll(LEAP_PERIOD);
    markSent(LEAP_PERIOD, user("admin").roles("ADMIN"), "success", "Abrechnung abgeschlossen");
    assertThat(periodStatus(LEAP_PERIOD)).isEqualTo("CLOSED");
  }
}

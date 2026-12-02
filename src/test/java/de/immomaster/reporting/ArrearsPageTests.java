package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** F-61: arrears list page and CSV export, with a mocked {@link ArrearsService}. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, ArrearsPageTests.FixedClock.class})
class ArrearsPageTests {

  /** "Today" is 15.03.2026 in Berlin. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2026-03-15T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  private static final LocalDate DATE = LocalDate.of(2026, 2, 28);
  private static final PropertySummary REFERENCE =
      new PropertySummary(
          9001L,
          "Fachinformatikerstraße 31",
          new Address("Fachinformatikerstraße", "31", "42651", "Solingen"),
          true);

  @Autowired MockMvc mvc;
  @MockitoBean ArrearsService arrears;
  @MockitoBean PropertyService properties;
  @Autowired ApplicationEvents events;

  private static final ArrearsEntry CRITICAL =
      entry(6, "V-2017-001", "Mietergemeinschaft2", "OG2_R", "1250.00", 1, AlertLevel.CRITICAL);
  private static final ArrearsEntry WARNING =
      entry(4, "V-2019-002", "Mieter4", "EG_R", "700.00", 3, AlertLevel.WARNING);
  private static final ArrearsEntry NOTICE =
      entry(15, "V-2025-014", "Mieter15", "EG_L", "30.00", 2, AlertLevel.INFO);

  @BeforeEach
  void setUp() {
    when(properties.findActive()).thenReturn(List.of(REFERENCE));
    when(properties.findById(9001L)).thenReturn(Optional.of(REFERENCE));
    when(arrears.arrears(any(), any())).thenReturn(List.of(CRITICAL, WARNING, NOTICE));
  }

  @Test
  @DisplayName(
      "F-61: list shows party, unit, lease, amount, since and level, sorted by level; party links"
          + " to the rent ledger")
  void listsArrears() throws Exception {
    String html = page("/reporting/arrears?propertyId=9001&referenceDate=2026-02-28", "CLERK");

    verify(arrears).arrears(9001L, DATE);
    assertThat(html)
        .contains("Fachinformatikerstraße 31", "28.02.2026")
        .contains("href=\"/ledger/leases/6\"", "Mietergemeinschaft2", "OG2_R", "V-2017-001")
        .contains("1.250,00 €", "05.01.2026", "badge level-critical")
        .contains("Mieter4", "700,00 €", "Mieter15", "30,00 €");
    assertThat(html.indexOf("Mietergemeinschaft2")).isLessThan(html.indexOf("Mieter4<"));
    assertThat(html.indexOf("Mieter4<")).isLessThan(html.indexOf("Mieter15"));
    assertThat(html).contains("Stufe ▼");
  }

  @Test
  @DisplayName("F-61: reference date defaults to today, all properties without a filter")
  void defaults() throws Exception {
    page("/reporting/arrears", "MANAGEMENT");

    verify(arrears).arrears(isNull(), eq(LocalDate.of(2026, 3, 15)));
  }

  @Test
  @DisplayName("F-61: filter by level")
  void filterByLevel() throws Exception {
    String html = page("/reporting/arrears?level=WARNING", "CLERK");

    assertThat(html).contains("Mieter4").doesNotContain("Mietergemeinschaft2", "Mieter15");
  }

  @Test
  @DisplayName("F-61: sortable by amount (ascending) and by since (oldest first)")
  void sort() throws Exception {
    String byAmount = page("/reporting/arrears?sort=amount&dir=asc", "CLERK");
    assertThat(byAmount.indexOf("Mieter15")).isLessThan(byAmount.indexOf("Mieter4<"));
    assertThat(byAmount.indexOf("Mieter4<")).isLessThan(byAmount.indexOf("Mietergemeinschaft2"));
    assertThat(byAmount).contains("Betrag ▲");

    String bySince = page("/reporting/arrears?sort=since", "CLERK");
    assertThat(bySince.indexOf("Mietergemeinschaft2")).isLessThan(bySince.indexOf("Mieter15"));
    assertThat(bySince.indexOf("Mieter15")).isLessThan(bySince.indexOf("Mieter4<"));
  }

  @Test
  @DisplayName("F-61: 25 rows per page")
  void paging() throws Exception {
    List<ArrearsEntry> many = new ArrayList<>();
    for (int i = 1; i <= 30; i++) {
      many.add(
          entry(
              i,
              "V-%02d".formatted(i),
              "Partei%02d".formatted(i),
              "U",
              "100.00",
              1,
              AlertLevel.INFO));
    }
    when(arrears.arrears(any(), any())).thenReturn(many);

    String first = page("/reporting/arrears", "CLERK");
    assertThat(first).contains("Partei25", "Seite 1 von 2 (30 Einträge)", "Weiter ›");
    assertThat(first).doesNotContain("Partei26");

    String second = page("/reporting/arrears?page=2", "CLERK");
    assertThat(second).contains("Partei26", "Partei30", "‹ Zurück").doesNotContain("Partei25<");
  }

  @Test
  @DisplayName(
      "F-61: CSV export of the filtered list (;, UTF-8 with BOM, German decimal comma, formula"
          + " injection neutralised)")
  void csvExport() throws Exception {
    when(arrears.arrears(any(), any()))
        .thenReturn(
            List.of(
                CRITICAL,
                WARNING,
                entry(16, "V-16", "=HYPERLINK(\"x\")", "A;1", "30.00", 2, AlertLevel.INFO)));
    MvcResult result =
        mvc.perform(
                get("/reporting/arrears/export?propertyId=9001&referenceDate=2026-02-28&sort=amount&dir=asc")
                    .with(user("u").roles("MANAGEMENT")))
            .andExpect(status().isOk())
            .andReturn();

    byte[] body = result.getResponse().getContentAsByteArray();
    assertThat(body).startsWith(0xEF, 0xBB, 0xBF);
    assertThat(result.getResponse().getHeader("Content-Disposition"))
        .contains("rueckstaende-2026-02-28.csv");
    assertThat(new String(body, 3, body.length - 3, StandardCharsets.UTF_8))
        .isEqualTo(
            "Liegenschaft;Fachinformatikerstraße 31\r\n"
                + "Stichtag;28.02.2026\r\n"
                + "Mietpartei;Einheit;Vertrag;Betrag (€);seit;Stufe\r\n"
                + "\"'=HYPERLINK(\"\"x\"\")\";\"A;1\";V-16;30,00;05.02.2026;Hinweis\r\n"
                + "Mieter4;EG_R;V-2019-002;700,00;05.03.2026;Warnung\r\n"
                + "Mietergemeinschaft2;OG2_R;V-2017-001;1250,00;05.01.2026;kritisch\r\n");
    verify(arrears).arrears(9001L, DATE);
    assertThat(events.stream(AuditEvent.class))
        .singleElement()
        .satisfies(event -> {
          assertThat(event.action()).isEqualTo("EXPORT_CREATED");
          assertThat(event.objectType()).isEqualTo("ArrearsList");
          assertThat(event.objectId()).isEqualTo("9001");
          assertThat(event.actor()).isEqualTo("u");
          assertThat(event.details())
              .containsEntry("referenceDate", "2026-02-28")
              .containsEntry("level", "ALL")
              .containsEntry("rows", "3");
        });
  }

  @Test
  @DisplayName("F-61: the CSV export applies the level filter")
  void csvExportFilteredByLevel() throws Exception {
    String csv =
        mvc.perform(get("/reporting/arrears/export?level=CRITICAL").with(user("u").roles("CLERK")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(csv).contains("Mietergemeinschaft2").doesNotContain("Mieter4;", "Mieter15");
  }

  @Test
  @DisplayName(
      "F-61: while the ledger is not ready (#15) the page says so, offers no CSV, and the export"
          + " leads back to the page instead of an empty file")
  void ledgerNotReady() throws Exception {
    when(arrears.arrears(any(), any()))
        .thenThrow(
            new ArrearsUnavailableException(
                new UnsupportedOperationException("Ledger not implemented yet: TODO #15")));

    assertThat(page("/reporting/arrears", "ADMIN"))
        .contains("Rückstände können angezeigt werden, sobald das Mietkonto fertig ist.")
        .doesNotContain("CSV-Export");
    mvc.perform(
            get("/reporting/arrears/export?propertyId=9001&referenceDate=2026-02-28")
                .with(user("u").roles("CLERK")))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl("/reporting/arrears?propertyId=9001&referenceDate=2026-02-28"));
    assertThat(events.stream(AuditEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-61: an unknown property shows a hint and all properties")
  void unknownProperty() throws Exception {
    String html = page("/reporting/arrears?propertyId=424242", "CLERK");

    assertThat(html)
        .contains("Die gewählte Liegenschaft gibt es nicht. Angezeigt werden alle Liegenschaften.");
    verify(arrears).arrears(isNull(), any());
  }

  @Test
  @DisplayName("F-61: a lease without a main tenant is still listed with a visible link text")
  void leaseWithoutParty() throws Exception {
    when(arrears.arrears(any(), any()))
        .thenReturn(List.of(entry(7, "V-7", "", "", "50.00", 2, AlertLevel.INFO)));

    assertThat(page("/reporting/arrears", "CLERK")).contains(">Vertrag V-7</a>");
  }

  @Test
  @DisplayName("F-61: readable by every role; anonymous users are sent to the login")
  void access() throws Exception {
    for (String role : List.of("ADMIN", "CLERK", "MANAGEMENT")) {
      page("/reporting/arrears", role);
    }
    mvc.perform(get("/reporting/arrears")).andExpect(status().is3xxRedirection());
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("u").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /** Oldest open due date: the 5th of month {@code month} of 2026. */
  private static ArrearsEntry entry(
      long leaseId,
      String leaseNumber,
      String party,
      String units,
      String amount,
      int month,
      AlertLevel level) {
    return new ArrearsEntry(
        leaseId,
        leaseNumber,
        9001,
        party,
        units,
        Money.of(amount),
        LocalDate.of(2026, month, 5),
        level);
  }
}

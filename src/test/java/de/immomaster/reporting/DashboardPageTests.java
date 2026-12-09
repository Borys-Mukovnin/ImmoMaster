package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.lease.OccupancyLease;
import de.immomaster.lease.OccupancyOverviewService;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.lease.UnitStatus;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.UnitType;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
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

/** F-60: dashboard page of figure 7 and its CSV export, with the services mocked. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, DashboardPageTests.FixedClock.class})
class DashboardPageTests {

  /** "Today" is 15.03.2026 in Berlin, so the default-date test can't fail at midnight. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2026-03-15T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  private static final LocalDate DATE = LocalDate.of(2026, 2, 28);
  private static final Address ADDRESS =
      new Address("Fachinformatikerstraße", "31", "42651", "Solingen");
  private static final PropertySummary REFERENCE =
      new PropertySummary(9001L, "Fachinformatikerstraße 31", ADDRESS, true);

  @Autowired MockMvc mvc;
  @Autowired ApplicationEvents events;
  @MockitoBean DashboardService dashboard;
  @MockitoBean AlertService alerts;
  @MockitoBean PropertyService properties;
  @MockitoBean ArrearsService arrears;
  @MockitoBean OccupancyOverviewService occupancy;
  @MockitoBean SettlementDeadlineService deadlines;

  @Test
  @DisplayName(
      "F-61: dashboard card 'Rückstände' shows the top 5 by level and amount with 'Alle"
          + " anzeigen ›' (figure 7)")
  void arrearsCard() throws Exception {
    List<ArrearsEntry> entries = new java.util.ArrayList<>();
    entries.add(
        new ArrearsEntry(
            6,
            "V-2017-001",
            9001,
            "Mietergemeinschaft2",
            "OG2_R",
            Money.of("1250.00"),
            LocalDate.of(2026, 1, 6),
            AlertLevel.CRITICAL));
    for (int i = 1; i <= 5; i++) {
      entries.add(
          new ArrearsEntry(
              100 + i,
              "V-INFO-" + i,
              9001,
              "Mieter" + (10 + i),
              "EG_" + i,
              Money.of("30.00"),
              LocalDate.of(2026, 2, 4),
              AlertLevel.INFO));
    }
    when(arrears.arrears(9001L, DATE)).thenReturn(entries);

    String html = page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK");

    assertThat(html)
        .contains("Mietergemeinschaft2", "OG2_R · seit 06.01.2026", "1.250,00 €")
        .contains("badge level-critical", ">kritisch<", "href=\"/ledger/leases/6\"")
        .contains("Mieter14", "badge level-info")
        .doesNotContain("Mieter15")
        .contains(
            "/reporting/arrears?propertyId=9001&amp;referenceDate=2026-02-28", "Alle anzeigen");
  }

  @BeforeEach
  void setUp() {
    when(properties.findActive()).thenReturn(List.of(REFERENCE));
    when(properties.findById(9001L)).thenReturn(Optional.of(REFERENCE));
    when(dashboard.keyFigures(any(), any())).thenReturn(t18(null));
    when(alerts.openAlerts(any(), any())).thenReturn(List.of());
  }

  @Test
  @DisplayName("F-60: page shows the six key figures and the alerts of figure 7, most severe first")
  void rendersFiguresAndAlerts() throws Exception {
    when(dashboard.keyFigures(9001L, DATE)).thenReturn(t18(9001L));
    when(alerts.openAlerts(9001L, DATE))
        .thenReturn(
            List.of(
                new Alert(
                    AlertLevel.CRITICAL,
                    "ARREARS",
                    "Mietrückstand kritisch: Mietergemeinschaft2 (OG2_R) – 1.250,00 €",
                    "Warmmiete Januar und Februar 2026 offen (§ 543 Abs. 2 Nr. 3 BGB).",
                    9001L,
                    "/ledger/leases/6",
                    "Zum Mietkonto"),
                Alert.withoutLink(
                    AlertLevel.WARNING,
                    "UNASSIGNED_PAYMENT",
                    "1 Zahlung ohne Zuordnung",
                    "Eingang 05.02.2026 über 625,00 €.",
                    null),
                new Alert(
                    AlertLevel.INFO,
                    "LEASE_END",
                    "Vertragsende in 31 Tagen",
                    "Vertrag V-2025-014 (EG_L, SP1) endet am 31.03.2026.",
                    9001L,
                    "/leases/1",
                    "Zum Vertrag")));

    String html = page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK");

    assertThat(html)
        .contains("Fachinformatikerstraße 31", "Stichtag <span>28.02.2026</span>")
        .contains("Mietverträge", "alle Wohnungen vermietet", "in 6 Mietparteien")
        .contains("387 m²", "von 387 m² · + 6 Stellplätze, 2 Garagen")
        .contains("2.800,00 €", "pro Monat · 33.600,00 € / Jahr")
        .contains("4.160,00 €", "inkl. 185,00 € Zusatz, 1.175,00 € VZ")
        .contains("7,24 €/m²", "über alle Wohnungen")
        .contains("Rückstände", "Belegung zum Stichtag", "Anstehende Termine")
        .contains("Warmmiete je Monat – Soll und Ist")
        .contains("href=\"/ledger/leases/6\"", "Zum Mietkonto", "kritisch: ", "icon-circle-x")
        .contains("Warnung: ", "icon-triangle-alert", "1 Zahlung ohne Zuordnung")
        .contains("href=\"/leases/1\"", "Zum Vertrag", "Hinweis: ", "icon-info")
        .contains("/dashboard/export?propertyId=9001&amp;referenceDate=2026-02-28");
    assertThat(html.indexOf("alert report-alert alert-danger"))
        .isLessThan(html.indexOf("alert report-alert alert-warning"));
    assertThat(html.indexOf("alert report-alert alert-warning"))
        .isLessThan(html.indexOf("alert report-alert alert-info"));
    assertThat(html).doesNotContain("NaN", "null", "Infinity");
  }

  @Test
  @DisplayName("F-60: card 'Anstehende Termine' lists charge, deletion run and deadline by date")
  void upcomingDates() throws Exception {
    LocalDate march = LocalDate.of(2026, 3, 1);
    when(dashboard.keyFigures(9001L, march)).thenReturn(t18(9001L));
    when(deadlines.deadlines(9001L, DATE))
        .thenReturn(
            List.of(
                new SettlementDeadline(
                    9001L,
                    2025,
                    null,
                    SettlementStatus.OPEN,
                    LocalDate.of(2026, 12, 31),
                    false,
                    false)));

    String html = page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK");

    assertThat(html)
        .contains(">01.03.2026</th>", "Automatische Sollstellung März", "6 Verträge · 4.160,00 €")
        .contains("Monatlicher Löschlauf", "Vorschlagsliste prüfen (3.7)")
        .contains(">31.12.2026</th>", "Frist Betriebskostenabrechnung 2025", "§ 556 Abs. 3 BGB")
        .doesNotContain("WVZ-Werte");
    assertThat(html.indexOf("Automatische Sollstellung"))
        .isLessThan(html.indexOf("Monatlicher Löschlauf"));
    assertThat(html.indexOf("Monatlicher Löschlauf"))
        .isLessThan(html.indexOf("Frist Betriebskostenabrechnung"));
    verify(dashboard).keyFigures(9001L, march);
  }

  @Test
  @DisplayName(
      "F-60: with all properties each deadline names its property; a deadline on the 1st"
          + " follows charge and deletion run")
  void upcomingDatesAllProperties() throws Exception {
    PropertySummary other = new PropertySummary(9002L, "Parkweg 2", ADDRESS, true);
    when(properties.findAll()).thenReturn(List.of(REFERENCE, other));
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(
                new SettlementDeadline(
                    9002L, 2024, 77L, SettlementStatus.OPEN, LocalDate.of(2026, 3, 1), true, false),
                new SettlementDeadline(
                    9001L, 2025, null, null, LocalDate.of(2026, 12, 31), false, false)));

    String html = page("/dashboard?referenceDate=2026-02-28", "MANAGEMENT");

    assertThat(html)
        .contains("§ 556 Abs. 3 BGB · Parkweg 2", "§ 556 Abs. 3 BGB · Fachinformatikerstraße 31");
    assertThat(html.indexOf("Monatlicher Löschlauf"))
        .isLessThan(html.indexOf("Frist Betriebskostenabrechnung 2024"));
    assertThat(html.indexOf("Frist Betriebskostenabrechnung 2024"))
        .isLessThan(html.indexOf("Frist Betriebskostenabrechnung 2025"));
  }

  @Test
  @DisplayName("F-60: reference date defaults to today; 'all properties' without a property ID")
  void defaultsToTodayAndAllProperties() throws Exception {
    String html = page("/dashboard", "MANAGEMENT");

    LocalDate today = LocalDate.of(2026, 3, 15); // FixedClock
    verify(dashboard).keyFigures(isNull(), eq(today));
    verify(alerts).openAlerts(isNull(), eq(today));
    assertThat(html).contains("<span>Alle Liegenschaften</span>", "value=\"" + today + "\"");
  }

  @Test
  @DisplayName("F-60: without rented living area the average shows a dash, no error value")
  void noAverageWithoutArea() throws Exception {
    DashboardFigures empty =
        new DashboardFigures(
            null,
            DATE,
            0,
            0,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            0,
            0,
            BigDecimal.ZERO,
            Map.of(),
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            null,
            Money.ZERO,
            Money.ZERO);
    when(dashboard.keyFigures(any(), any())).thenReturn(empty);

    String html = page("/dashboard?referenceDate=2026-02-28", "CLERK");

    assertThat(html).contains(">–<", "keine Einheiten im Bestand", "0,00 €");
  }

  @Test
  @DisplayName("F-60: an unknown property shows a German message and falls back to all")
  void unknownProperty() throws Exception {
    when(properties.findById(4711L)).thenReturn(Optional.empty());

    String html = page("/dashboard?propertyId=4711&referenceDate=2026-02-28", "CLERK");

    assertThat(html).contains("Die gewählte Liegenschaft gibt es nicht.");
    verify(dashboard).keyFigures(isNull(), eq(DATE));
  }

  @Test
  @DisplayName("F-60: without any property the page shows an empty state instead of figures")
  void emptyStateWithoutProperties() throws Exception {
    when(properties.findActive()).thenReturn(List.of());

    String html = page("/dashboard", "CLERK");

    assertThat(html)
        .contains("Es ist noch keine Liegenschaft angelegt.")
        .doesNotContain("Kaltmiete");
    verify(dashboard, never()).keyFigures(any(), any());
  }

  @Test
  @DisplayName("F-60/F-01: if every property is deactivated, 'all' shows zero figures and a note")
  void allPropertiesDeactivated() throws Exception {
    when(properties.findActive()).thenReturn(List.of());
    when(properties.findAll())
        .thenReturn(List.of(new PropertySummary(9001L, "Verkauft", ADDRESS, false)));

    String html = page("/dashboard?referenceDate=2026-02-28", "CLERK");

    assertThat(html)
        .contains("Alle Liegenschaften sind deaktiviert.", "Kaltmiete")
        .doesNotContain("Es ist noch keine Liegenschaft angelegt.");
    verify(dashboard).keyFigures(isNull(), eq(DATE));
  }

  @Test
  @DisplayName("F-60/3.5: a property name starting with '=' can't run as a formula in Excel")
  void csvExportNeutralisesFormulas() throws Exception {
    PropertySummary formula = new PropertySummary(9003L, "=1+1", ADDRESS, true);
    when(properties.findById(9003L)).thenReturn(Optional.of(formula));

    byte[] bytes =
        mvc.perform(
                get("/dashboard/export?propertyId=9003&referenceDate=2026-02-28")
                    .with(user("c").roles("CLERK")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    assertThat(csv.split("\r\n")).contains("Liegenschaft;'=1+1;");
  }

  @Test
  @DisplayName("F-81: the key-figure export is logged with user, property and reference date")
  void exportIsAudited() throws Exception {
    when(dashboard.keyFigures(9001L, DATE)).thenReturn(t18(9001L));
    mvc.perform(
            get("/dashboard/export?propertyId=9001&referenceDate=2026-02-28")
                .with(user("c").roles("CLERK")))
        .andExpect(status().isOk());
    mvc.perform(get("/dashboard/export").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isOk());

    assertThat(events.stream(AuditEvent.class))
        .satisfiesExactly(
            event -> {
              assertThat(event.action()).isEqualTo("EXPORT_CREATED");
              assertThat(event.objectType()).isEqualTo("DashboardFigures");
              assertThat(event.objectId()).isEqualTo("9001");
              assertThat(event.actor()).isEqualTo("c");
              assertThat(event.details()).containsEntry("referenceDate", "2026-02-28");
            },
            event -> {
              assertThat(event.objectId()).isNull();
              assertThat(event.actor()).isEqualTo("m");
              assertThat(event.details()).containsEntry("referenceDate", "2026-03-15");
            });
  }

  @Test
  @DisplayName("F-81: showing the dashboard is not an export and is not logged")
  void pageIsNotAudited() throws Exception {
    page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK");
    assertThat(events.stream(AuditEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-60/3.5: CSV export of the key figures, ';'-separated, UTF-8 with BOM for Excel")
  void csvExport() throws Exception {
    PropertySummary semicolon = new PropertySummary(9002L, "Haus; \"Nord\"", ADDRESS, true);
    when(properties.findById(9002L)).thenReturn(Optional.of(semicolon));
    when(dashboard.keyFigures(9002L, DATE)).thenReturn(t18(9002L));

    MvcResult result =
        mvc.perform(
                get("/dashboard/export?propertyId=9002&referenceDate=2026-02-28")
                    .with(user("c").roles("CLERK")))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition", "attachment; filename=\"dashboard-2026-02-28.csv\""))
            .andReturn();

    byte[] bytes = result.getResponse().getContentAsByteArray();
    assertThat(bytes).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    assertThat(csv.split("\r\n"))
        .contains(
            "Liegenschaft;\"Haus; \"\"Nord\"\"\";",
            "Stichtag;28.02.2026;",
            "Kennzahl;Wert;Einheit",
            "Aktive Mietverträge;6;",
            "Personen;9;",
            "Vermietete Wohnfläche;387,00;m²",
            "Leerstandsquote Fläche;0,0;%",
            "Kaltmiete;2800,00;€/Monat",
            "Zusatzmiete;185,00;€/Monat",
            "Vorauszahlungen;1175,00;€/Monat",
            "Warmmiete;4160,00;€/Monat",
            "Ø Kaltmiete je m²;7,24;€/m²",
            "Kaltmiete Hochrechnung;33600,00;€/Jahr",
            "Kaltmiete Soll im Jahr;33350,00;€/Jahr");
  }

  @Test
  @DisplayName("F-60: every role may open the dashboard; anonymous users go to the login")
  void accessPerRole() throws Exception {
    for (String role : List.of("ADMIN", "CLERK", "MANAGEMENT")) {
      mvc.perform(get("/dashboard").with(user(role.toLowerCase()).roles(role)))
          .andExpect(status().isOk());
      mvc.perform(get("/dashboard/export").with(user(role.toLowerCase()).roles(role)))
          .andExpect(status().isOk());
    }
    mvc.perform(get("/dashboard"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login"));
    mvc.perform(get("/dashboard/export"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login"));
  }

  @Test
  @DisplayName(
      "F-60, F-03: card 'Belegung zum Stichtag' lists the apartments with area, party, lease and"
          + " status from the occupancy overview (figure 7)")
  void occupancyCard() throws Exception {
    when(occupancy.overview(9001L, DATE))
        .thenReturn(
            List.of(
                unit(
                    "EG_L",
                    UnitType.APARTMENT,
                    "58.00",
                    UnitStatus.RENTED,
                    "V-2025-014",
                    "Mieter15"),
                unit("G1", UnitType.GARAGE, null, UnitStatus.RENTED, "V-2019-002", "Mieter4"),
                unit(
                    "OG2_R",
                    UnitType.APARTMENT,
                    "59.50",
                    UnitStatus.TERMINATED,
                    "V-2017-001",
                    "Mietergemeinschaft2"),
                unit("S1", UnitType.PARKING_SPACE, null, UnitStatus.VACANT, null, null),
                unit(
                    "S2",
                    UnitType.PARKING_SPACE,
                    null,
                    UnitStatus.RENTED,
                    "V-2019-002",
                    "Mieter4")));

    String card = card(page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK"));

    assertThat(card)
        .containsSubsequence(
            "Einheit",
            "Fläche",
            "Mietpartei",
            "Vertrag",
            "Status",
            "EG_L",
            "58 m²",
            "Mieter15",
            "V-2025-014",
            "status-rented",
            "vermietet",
            "OG2_R",
            "59,5 m²",
            "Mietergemeinschaft2",
            "V-2017-001",
            "status-terminated",
            "gekündigt")
        .contains("Weitere 3 Einheiten: 2 vermietet, 1 frei")
        .contains(
            "href=\"/properties/9001/occupancy?referenceDate=2026-02-28\">Mieteinheiten <span class=\"icon icon-chevron-right\" aria-hidden=\"true\"></span></a>")
        .doesNotContain(">G1<", ">S1<");
  }

  @Test
  @DisplayName("F-60, F-03: every status is shown with the label of the F-03 overview")
  void occupancyStatusLabels() throws Exception {
    when(occupancy.overview(9001L, DATE))
        .thenReturn(
            List.of(
                unit("A", UnitType.APARTMENT, "50", UnitStatus.RENTED, "V-1", "Mieter1"),
                unit("B", UnitType.APARTMENT, "50", UnitStatus.TERMINATED, "V-2", "Mieter2"),
                unit("C", UnitType.APARTMENT, "50", UnitStatus.VACANT, null, null),
                unit("D", UnitType.APARTMENT, "50", UnitStatus.BLOCKED, null, null)));

    assertThat(card(page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "MANAGEMENT")))
        .containsSubsequence(
            "class=\"badge status-rented\">vermietet<",
            "class=\"badge status-terminated\">gekündigt<",
            "class=\"badge status-vacant\">frei<",
            "class=\"badge status-blocked\">gesperrt<");
  }

  @Test
  @DisplayName(
      "F-60: with 'all properties' the occupancy card asks to choose a property and loads nothing")
  void occupancyNeedsProperty() throws Exception {
    String card = card(page("/dashboard?referenceDate=2026-02-28", "CLERK"));

    assertThat(card)
        .contains("Bitte oben eine Liegenschaft wählen")
        .doesNotContain("<table", "/occupancy?");
    verify(occupancy, never()).overview(anyLong(), any());
  }

  @Test
  @DisplayName("F-60: a property without units shows a note instead of an empty table")
  void occupancyWithoutUnits() throws Exception {
    when(occupancy.overview(9001L, DATE)).thenReturn(List.of());

    assertThat(card(page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK")))
        .contains("Diese Liegenschaft hat keine Mieteinheiten.")
        .doesNotContain("<table");
  }

  @Test
  @DisplayName("F-60: a property with only one garage shows no table, just the summary line")
  void occupancyWithoutApartments() throws Exception {
    when(occupancy.overview(9001L, DATE))
        .thenReturn(List.of(unit("G1", UnitType.GARAGE, null, UnitStatus.BLOCKED, null, null)));

    assertThat(card(page("/dashboard?propertyId=9001&referenceDate=2026-02-28", "CLERK")))
        .contains("Weitere Einheit: 1 gesperrt")
        .doesNotContain("<table", "keine Mieteinheiten");
  }

  /** The occupancy card of the page. */
  private static String card(String html) {
    int start = html.indexOf("id=\"occupancy\"");
    assertThat(start).isPositive();
    return html.substring(start, html.indexOf("</section>", start));
  }

  private static UnitOccupancy unit(
      String code, UnitType type, String area, UnitStatus status, String lease, String tenant) {
    List<OccupancyLease> current =
        lease == null
            ? List.of()
            : List.of(
                new OccupancyLease(
                    1,
                    lease,
                    BigDecimal.ONE,
                    DateRange.from(LocalDate.of(2020, 1, 1)),
                    null,
                    status == UnitStatus.TERMINATED ? LocalDate.of(2026, 1, 15) : null,
                    List.of(tenant)));
    return new UnitOccupancy(
        code.hashCode(),
        code,
        type,
        null,
        area == null ? null : new BigDecimal(area),
        status,
        current.isEmpty() ? BigDecimal.ZERO : BigDecimal.ONE,
        current,
        current,
        status == UnitStatus.BLOCKED ? "Renovierung" : null);
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("u").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /** T-18 reference values at the reference date. */
  private static DashboardFigures t18(Long propertyId) {
    return new DashboardFigures(
        propertyId,
        DATE,
        6,
        9,
        new BigDecimal("387"),
        new BigDecimal("387"),
        BigDecimal.ZERO,
        14,
        0,
        BigDecimal.ZERO,
        Map.of(UnitType.APARTMENT, 6, UnitType.PARKING_SPACE, 6, UnitType.GARAGE, 2),
        Money.of("2800"),
        Money.of("185"),
        Money.of("1175"),
        Money.of("4160"),
        new BigDecimal("2800").divide(new BigDecimal("387"), 10, java.math.RoundingMode.HALF_UP),
        Money.of("33600"),
        Money.of("33350"));
  }
}

package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import java.time.Month;
import java.time.Year;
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

/** F-62: cashflow report page and its CSV export, with the services mocked. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, CashflowPageTests.FixedClock.class})
class CashflowPageTests {

  /** "Today" is 15.03.2026 in Berlin, so the default year is 2026. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2026-03-15T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  private static final Year YEAR = Year.of(2026);
  private static final Address ADDRESS =
      new Address("Fachinformatikerstraße", "31", "42651", "Solingen");
  private static final PropertySummary REFERENCE =
      new PropertySummary(9001L, "Fachinformatikerstraße 31", ADDRESS, true);

  @Autowired MockMvc mvc;
  @Autowired ApplicationEvents events;
  @MockitoBean CashflowService cashflow;
  @MockitoBean PropertyService properties;

  @BeforeEach
  void setUp() {
    when(properties.findActive()).thenReturn(List.of(REFERENCE));
    when(properties.findById(9001L)).thenReturn(Optional.of(REFERENCE));
    when(cashflow.report(any(), any())).thenAnswer(i -> report(i.getArgument(0), i.getArgument(1)));
  }

  @Test
  @DisplayName("F-62: page shows 12 months, the totals row, due vs paid and unassigned payments")
  void rendersReport() throws Exception {
    String html = page("/reporting/cashflow?propertyId=9001&year=2026", "MANAGEMENT");

    assertThat(html)
        .contains("<li class=\"breadcrumb-item\"><a href=\"/reports\">Berichte</a></li>");

    assertThat(html)
        .contains(
            "Cashflow-Bericht",
            "Fachinformatikerstraße 31",
            "Januar",
            "Dezember",
            "Summe 2026",
            "Jahres-Soll Mieten",
            "50.400,00 €", // due 12 x 4,200
            "46.200,00 €", // paid 11 x 4,200
            "4.200,00 €", // open
            "12.600,00 €", // expenses in June
            "-8.400,00 €", // June: 4,200 - 12,600
            "Zahlungen ohne Zuordnung (alle Liegenschaften, in keiner Summe enthalten)",
            "625,00 €",
            "/reporting/cashflow/export?propertyId=9001&amp;year=2026");
    assertThat(html).contains("class=\"num neg\"");
    verify(cashflow).report(9001L, YEAR);
  }

  @Test
  @DisplayName("F-62: without parameters: all properties and the current year")
  void defaults() throws Exception {
    String html = page("/reporting/cashflow", "CLERK");

    assertThat(html).contains("Alle Liegenschaften", "Summe 2026");
    verify(cashflow).report(isNull(), eq(YEAR));
  }

  @Test
  @DisplayName("F-62/3.5: a year out of range shows a hint and the current year, no error page")
  void yearOutOfRange() throws Exception {
    String html = page("/reporting/cashflow?year=1999", "CLERK");

    assertThat(html).contains("Bitte ein Jahr zwischen 2000 und 2100 wählen.", "Summe 2026");
  }

  @Test
  @DisplayName("F-62/3.5: a wrong year and an unknown property are both reported")
  void bothErrorsShown() throws Exception {
    String html = page("/reporting/cashflow?propertyId=4711&year=3000", "CLERK");

    assertThat(html)
        .contains(
            "Bitte ein Jahr zwischen 2000 und 2100 wählen.",
            "Die gewählte Liegenschaft gibt es nicht.");
  }

  @Test
  @DisplayName("F-62: an unknown property falls back to all properties with a message")
  void unknownProperty() throws Exception {
    String html = page("/reporting/cashflow?propertyId=4711&year=2026", "CLERK");

    assertThat(html).contains("Die gewählte Liegenschaft gibt es nicht.");
    verify(cashflow).report(isNull(), eq(YEAR));
  }

  @Test
  @DisplayName("F-62: no properties yet: hint instead of an empty report")
  void noProperties() throws Exception {
    when(properties.findActive()).thenReturn(List.of());
    when(properties.findAll()).thenReturn(List.of());

    String html = page("/reporting/cashflow", "CLERK");

    assertThat(html).contains("Es ist noch keine Liegenschaft angelegt.").doesNotContain("Summe");
  }

  @Test
  @DisplayName("F-62/3.5: CSV export, ';'-separated, UTF-8 with BOM, totals and unassigned line")
  void csvExport() throws Exception {
    MvcResult result =
        mvc.perform(
                get("/reporting/cashflow/export?propertyId=9001&year=2026")
                    .with(user("c").roles("CLERK")))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8"))
            .andExpect(
                header()
                    .string("Content-Disposition", "attachment; filename=\"cashflow-2026.csv\""))
            .andReturn();

    byte[] bytes = result.getResponse().getContentAsByteArray();
    assertThat(bytes).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
    assertThat(csv.split("\r\n"))
        .hasSize(17)
        .startsWith(
            "Liegenschaft;Fachinformatikerstraße 31",
            "Jahr;2026",
            "Monat;Einnahmen;Ausgaben;Saldo;Soll Mieten;Ist Mieten;Offen Mieten",
            "Januar;4200,00;0,00;4200,00;4200,00;4200,00;0,00")
        .contains(
            "Juni;4200,00;12600,00;-8400,00;4200,00;4200,00;0,00",
            "Dezember;0,00;0,00;0,00;4200,00;0,00;4200,00",
            "Summe;46200,00;12600,00;33600,00;50400,00;46200,00;4200,00",
            "Zahlungen ohne Zuordnung (alle Liegenschaften, in keiner Summe enthalten);625,00");
  }

  @Test
  @DisplayName(
      "F-81: the cashflow export is logged with user, property and year; all properties without ID")
  void exportIsAudited() throws Exception {
    mvc.perform(
            get("/reporting/cashflow/export?propertyId=9001&year=2026")
                .with(user("c").roles("CLERK")))
        .andExpect(status().isOk());
    mvc.perform(get("/reporting/cashflow/export?year=2025").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isOk());

    assertThat(events.stream(AuditEvent.class))
        .satisfiesExactly(
            event -> {
              assertThat(event.action()).isEqualTo("EXPORT_CREATED");
              assertThat(event.objectType()).isEqualTo("CashflowReport");
              assertThat(event.objectId()).isEqualTo("9001");
              assertThat(event.actor()).isEqualTo("c");
              assertThat(event.details()).containsEntry("year", "2026");
            },
            event -> {
              assertThat(event.objectId()).isNull();
              assertThat(event.actor()).isEqualTo("m");
              assertThat(event.details()).containsEntry("year", "2025");
            });
  }

  @Test
  @DisplayName("F-81: showing the cashflow report is not an export and is not logged")
  void pageIsNotAudited() throws Exception {
    page("/reporting/cashflow?propertyId=9001&year=2026", "CLERK");
    assertThat(events.stream(AuditEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-62: every role may open the report and export it; anonymous users go to login")
  void accessPerRole() throws Exception {
    for (String role : List.of("ADMIN", "CLERK", "MANAGEMENT")) {
      mvc.perform(get("/reporting/cashflow").with(user(role.toLowerCase()).roles(role)))
          .andExpect(status().isOk());
      mvc.perform(get("/reporting/cashflow/export").with(user(role.toLowerCase()).roles(role)))
          .andExpect(status().isOk());
    }
    mvc.perform(get("/reporting/cashflow"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login"));
    mvc.perform(get("/reporting/cashflow/export"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login"));
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("u").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  /**
   * Rent of 4,200 due every month and paid except in December, invoices of 12,600 in June, 625 of
   * unassigned payments in February.
   */
  private static CashflowReport report(Long propertyId, Year year) {
    List<CashflowMonth> months = new ArrayList<>();
    for (Month m : Month.values()) {
      Money paid = m == Month.DECEMBER ? Money.ZERO : Money.of("4200");
      months.add(
          new CashflowMonth(
              year.atMonth(m),
              paid,
              m == Month.JUNE ? Money.of("12600") : Money.ZERO,
              Money.of("4200"),
              paid,
              m == Month.FEBRUARY ? Money.of("625") : Money.ZERO));
    }
    return new CashflowReport(propertyId, year, months);
  }
}

package de.immomaster.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostDetails;
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** UC-10 steps 1–3 and F-40 on {@code settlement/wizard.sql}; cost data comes from mocks. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/settlement/wizard.sql")
@WithMockUser(roles = "CLERK")
class SettlementWizardPagesTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long PROPERTY = 7801;
  private static final int YEAR = 2025;

  @Autowired MockMvc mvc;
  @Autowired SettlementService settlements;

  @MockitoBean CostService costs;
  @MockitoBean FuelService fuel;
  @MockitoBean Co2CostService co2;
  @MockitoBean SettlementDeadlineService deadlines;

  private long period() {
    return settlements.createPeriod(PROPERTY, YEAR);
  }

  private static CostItemSummary item(String name, String amount, boolean allocatable) {
    return item(name, amount, allocatable, BigDecimal.ONE);
  }

  private static CostItemSummary item(
      String name, String amount, boolean allocatable, BigDecimal factor) {
    return new CostItemSummary(
        1,
        PROPERTY,
        YEAR,
        1,
        "Grundsteuer",
        1,
        allocatable,
        false,
        name,
        null,
        null,
        null,
        "NHN",
        "Wohnfläche",
        AllocationMethod.NHN,
        factor,
        2,
        Money.of(amount));
  }

  @Test
  @DisplayName("F-40, UC-10 step 1: periods of a property with status; clerks may create one")
  void stepOne() throws Exception {
    mvc.perform(get("/settlements").with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Assistentenhaus"),
                        containsString("Altbau (deaktiviert)"),
                        containsString("noch keine Abrechnungsperiode angelegt"),
                        containsString("Periode anlegen (Kalenderjahr)"),
                        containsString("aria-current=\"step\">1 Periode"),
                        containsString("aria-disabled=\"true\">2 Kosten"))));

    mvc.perform(
            post("/settlements")
                .with(CLERK)
                .with(csrf())
                .param("property", "7801")
                .param("year", "2025"))
        .andExpect(status().is3xxRedirection())
        .andExpect(flash().attribute("success", "Abrechnungsperiode 2025 angelegt."));
    long id = settlements.findPeriod(PROPERTY, YEAR).orElseThrow().id();
    assertThat(settlements.findPeriod(id).orElseThrow().status()).isEqualTo(SettlementStatus.OPEN);

    mvc.perform(get("/settlements").param("property", "7801").with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("01.01.2025 – 31.12.2025"),
                        containsString("Offen"),
                        containsString("/settlements/" + id + "/costs"))));
  }

  @Test
  @DisplayName("F-40: a second period for the same year is refused with the German message")
  void duplicatePeriod() throws Exception {
    period();
    mvc.perform(
            post("/settlements")
                .with(CLERK)
                .with(csrf())
                .param("property", "7801")
                .param("year", "2025"))
        .andExpect(redirectedUrl("/settlements?property=7801"))
        .andExpect(flash().attributeExists("error"));
  }

  @Test
  @DisplayName("UC-10 step 2: cost items with key, invoices and sums; deadline hint as in figure 6")
  void stepTwo() throws Exception {
    long id = period();
    when(costs.costItems(PROPERTY, YEAR))
        .thenReturn(List.of(item("Grundsteuer", "1234.56", true), item("Bankgebühr", "10", false)));
    when(deadlines.deadlines(any(), any()))
        .thenReturn(
            List.of(
                new SettlementDeadline(
                    PROPERTY,
                    YEAR,
                    id,
                    SettlementStatus.OPEN,
                    LocalDate.of(2026, 12, 31),
                    true,
                    false)));

    mvc.perform(get("/settlements/{id}/costs", id).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Betriebskostenabrechnung 2025 – Kosten prüfen"),
                        containsString("Schritt 2 von 6"),
                        containsString("NHN – Wohnfläche"),
                        containsString("1.234,56 €"),
                        containsString("nicht umlagefähig"),
                        containsString("10,00 €"),
                        containsString(
                            "Abrechnungsfrist nach § 556 Abs. 3 BGB endet am 31.12.2026"),
                        containsString("/costs?property=7801&amp;year=2025"))));
  }

  @Test
  @DisplayName("UC-10 step 3: WVZ values, fuel, CO2 and the heating split")
  void stepThree() throws Exception {
    long id = period();
    when(costs.consumptionReadings(PROPERTY, YEAR))
        .thenReturn(
            List.of(
                new ConsumptionReadingSummary(
                    1, PROPERTY, YEAR, "WVZ_W", 1, 1L, new BigDecimal("12.5")),
                new ConsumptionReadingSummary(
                    2, PROPERTY, YEAR, "WVZ_W", 2, null, new BigDecimal("2"))));
    when(fuel.fuelCosts(PROPERTY, YEAR))
        .thenReturn(
            Optional.of(
                new FuelCosts(
                    PROPERTY,
                    YEAR,
                    new BigDecimal("1000"),
                    Money.of("800"),
                    new BigDecimal("2000"),
                    Money.of("1600"),
                    new BigDecimal("500"),
                    Money.of("400"),
                    new BigDecimal("2500"),
                    Money.of("2000"))));
    when(co2.find(PROPERTY, YEAR))
        .thenReturn(
            Optional.of(
                new Co2CostDetails(1, PROPERTY, YEAR, Money.of("120"), new BigDecimal("1500"), 0)));
    when(costs.heatingCostSplit(PROPERTY, YEAR))
        .thenReturn(
            Optional.of(
                HeatingCostSplit.of(
                    PROPERTY,
                    YEAR,
                    Money.of("2000"),
                    Money.of("689.53"),
                    BigDecimal.valueOf(70),
                    AllocationMethod.NHN)));

    mvc.perform(get("/settlements/{id}/consumption", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("WVZ_W"),
                        containsString("14,500"),
                        containsString("2.000,00 €"),
                        containsString("2.500,000"),
                        containsString("120,00 €"),
                        containsString("Verbrauchsanteil (70 %)"),
                        containsString("2.689,53 €"),
                        containsString("Grundkosten (30 %, Schlüssel NHN)"))));
  }

  @Test
  @DisplayName("UC-10 step 3: missing data is named instead of empty fields")
  void stepThreeEmpty() throws Exception {
    long id = period();
    mvc.perform(get("/settlements/{id}/consumption", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Keine Verbrauchswerte erfasst."),
                        containsString("Kein Stichtagsbestand Brennstoff erfasst."),
                        containsString("Keine CO2-Kosten erfasst."),
                        containsString("Die Heizkosten lassen sich noch nicht aufteilen."),
                        not(containsString("Abrechnungsfrist")))));
  }

  @Test
  @DisplayName("UC-10: management sees the steps read-only; creating a period is 403")
  void managementReadOnly() throws Exception {
    period();
    mvc.perform(get("/settlements").param("property", "7801").with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Periode anlegen"))));
    mvc.perform(
            post("/settlements")
                .with(MANAGEMENT)
                .with(csrf())
                .param("property", "7801")
                .param("year", "2024"))
        .andExpect(status().isForbidden());
    assertThat(settlements.findPeriod(PROPERTY, 2024)).isEmpty();
  }

  @Test
  @DisplayName("UC-10 step 2: the allocation amount (invoices × factor, R-06) makes up the total")
  void allocationFactor() throws Exception {
    long id = period();
    when(costs.costItems(PROPERTY, YEAR))
        .thenReturn(List.of(item("Hauswart", "1000", true, new BigDecimal("0.5"))));
    mvc.perform(get("/settlements/{id}/costs", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("1.000,00 €"),
                        containsString(">0,5<"),
                        containsString("500,00 €"))));
  }

  @Test
  @DisplayName("UC-10: all 6 steps are linked")
  void progressBar() throws Exception {
    long id = period();
    mvc.perform(get("/settlements/{id}/consumption", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("href=\"/settlements/" + id + "/costs\""),
                        containsString(">2 Kosten</a>"),
                        containsString("aria-current=\"step\">3 Verbrauch"),
                        containsString(">4 Berechnen</a>"),
                        containsString(">5 Freigeben</a>"),
                        containsString("href=\"/settlements/" + id + "/letters\""),
                        containsString(">6 Schreiben</a>"))));
  }

  @Test
  @DisplayName("F-40: a missing or invalid year gets a German message; ADMIN may create a period")
  void yearInput() throws Exception {
    for (String year : new String[] {"", "abc", "20251"}) {
      mvc.perform(
              post("/settlements")
                  .with(user("a").roles("ADMIN"))
                  .with(csrf())
                  .param("property", "7801")
                  .param("year", year))
          .andExpect(redirectedUrl("/settlements?property=7801"))
          .andExpect(
              flash()
                  .attribute("error", "Bitte das Abrechnungsjahr als Zahl angeben, z. B. 2025."));
    }
    mvc.perform(
            post("/settlements")
                .with(user("a").roles("ADMIN"))
                .with(csrf())
                .param("property", "7801")
                .param("year", "2024"))
        .andExpect(status().is3xxRedirection());
    assertThat(settlements.findPeriod(PROPERTY, 2024)).isPresent();
  }

  @Test
  @DisplayName("UC-10: an unknown period is not found")
  void unknownPeriod() throws Exception {
    mvc.perform(get("/settlements/{id}/costs", 999_999).with(CLERK))
        .andExpect(status().isNotFound());
  }
}

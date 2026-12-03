package de.immomaster.costs.web;

import static de.immomaster.costs.web.PageMatchers.postFormWithCsrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** F-33, F-34: the heating page with fuel data and heating cost split. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "CLERK")
class HeatingPageTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired FuelService fuel;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Heizhaus', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
  }

  /** T-06/T-08 data: fuel costs 2,175.55 €; heating items 166.12 € + 347.86 €. */
  private void recordReferenceYear() {
    fuel.recordStockReading(
        propertyId,
        LocalDate.of(2024, 12, 31),
        new BigDecimal("9441"),
        new BigDecimal("20000"),
        "MESSUNG",
        Money.of("2862.23"));
    fuel.recordDelivery(
        propertyId,
        LocalDate.of(2025, 3, 10),
        "Pellets GmbH",
        new BigDecimal("8800"),
        "kg",
        Money.of("2587.20"));
    fuel.recordStockReading(
        propertyId, LocalDate.of(2025, 12, 31), new BigDecimal("11065"), null, "MESSUNG", null);
    heatingItem(4, "Wartung Heizung", "166.12");
    heatingItem(5, "Heizstrom", "347.86");
  }

  private void heatingItem(int betrkvNumber, String name, String amount) {
    long item =
        jdbc.queryForObject(
            "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
                + " VALUES (?, 2025, (SELECT id FROM cost_type WHERE betrkv_number = ?),"
                + " (SELECT id FROM allocation_key WHERE code = 'NHN'), ?) RETURNING id",
            Long.class,
            propertyId,
            betrkvNumber,
            name);
    jdbc.update(
        "INSERT INTO invoice (cost_item_id, invoice_date, service_from, service_to, amount)"
            + " VALUES (?, DATE '2025-03-01', DATE '2025-01-01', DATE '2025-12-31', ?)",
        item,
        new BigDecimal(amount));
  }

  private String page() {
    return "/costs/heating?property=" + propertyId + "&year=2025";
  }

  @Test
  @DisplayName("F-33/F-34: the page shows deliveries, readings, FIFO fuel costs and the T-08 split")
  void showsFuelAndHeatingSplit() throws Exception {
    recordReferenceYear();

    mvc.perform(get(page()).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Heizhaus · Abrechnungsjahr 2025")))
        .andExpect(content().string(containsString(">10.03.2025<")))
        .andExpect(content().string(containsString(">8.800 kg<")))
        .andExpect(content().string(containsString(">2.587,20 €<")))
        .andExpect(content().string(containsString(">31.12.2024<")))
        .andExpect(content().string(containsString(">11.065<")))
        .andExpect(content().string(containsString(">3.273,88 €<")))
        .andExpect(content().string(containsString(">7.176<")))
        .andExpect(content().string(containsString(">2.175,55 €<")))
        .andExpect(content().string(containsString(">513,98 €<")))
        .andExpect(content().string(containsString(">2.689,53 €<")))
        .andExpect(content().string(containsString("Grundkosten (30 %, AGT – Gradtage)")))
        .andExpect(content().string(containsString(">806,86 €<")))
        .andExpect(
            content().string(containsString("Verbrauchskosten (70 %, WVZ – Wärmeverbrauch)")))
        .andExpect(content().string(containsString(">1.882,67 €<")))
        .andExpect(content().string(postFormWithCsrf("/costs/heating/deliveries")))
        .andExpect(content().string(postFormWithCsrf("/costs/heating/stock-readings")));
  }

  @Test
  @DisplayName("F-33: a missing closing stock is shown on the page instead of fuel costs")
  void showsFuelProblem() throws Exception {
    fuel.recordDelivery(
        propertyId, LocalDate.of(2025, 3, 10), null, BigDecimal.TEN, "kg", Money.of("10.00"));

    mvc.perform(get(page()).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content().string(containsString("Für den 31.12.2025 fehlt die Bestandsablesung")));
  }

  @Test
  @DisplayName("F-33: a delivery with German numbers is recorded and the page reloads")
  void recordDelivery() throws Exception {
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2025-03-10")
                .param("supplier", "Pellets GmbH")
                .param("quantity", "1.500,5")
                .param("unit", "kg")
                .param("amount", "1.234,56 €"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl(page()))
        .andExpect(flash().attribute("success", "Lieferung gespeichert."));

    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();
    assertThat(delivery.quantity()).isEqualByComparingTo("1500.5");
    assertThat(delivery.amount()).isEqualTo(Money.of("1234.56"));
  }

  @Test
  @DisplayName("F-33: invalid input and business rule errors are shown on the form")
  void invalidDelivery() throws Exception {
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2025-03-10")
                .param("quantity", "viel")
                .param("unit", "kg")
                .param("amount", "10"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte die Liefermenge als Zahl angeben")))
        .andExpect(content().string(containsString("value=\"viel\"")));
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2025-03-10")
                .param("quantity", "1,0001")
                .param("unit", "kg")
                .param("amount", "10"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("höchstens 3 Nachkommastellen")));
    assertThat(fuel.deliveries(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName("F-33/BR-08: a delivery in a released settlement period is refused on the form")
  void lockedDelivery() throws Exception {
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(2025, 6, 1))));

    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2025-03-10")
                .param("quantity", "10")
                .param("unit", "kg")
                .param("amount", "10"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("alert")))
        .andExpect(content().string(containsString("value=\"2025-03-10\"")));
    assertThat(fuel.deliveries(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName("F-33/F-85: a delivery is edited with its version, and deleted")
  void editAndDeleteDelivery() throws Exception {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();

    mvc.perform(get(page() + "&delivery=" + delivery.id()).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"2.587,20\"")))
        .andExpect(content().string(containsString("Lieferung speichern")));
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("id", String.valueOf(delivery.id()))
                .param("version", String.valueOf(delivery.version() + 5))
                .param("date", "2025-03-10")
                .param("quantity", "8.800")
                .param("unit", "kg")
                .param("amount", "2.600,00"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")));
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("id", String.valueOf(delivery.id()))
                .param("version", String.valueOf(delivery.version()))
                .param("date", "2025-03-10")
                .param("quantity", "8.800")
                .param("unit", "kg")
                .param("amount", "2.600,00"))
        .andExpect(status().is3xxRedirection());
    em.flush();
    FuelDeliveryDetails changed = fuel.deliveries(propertyId, 2025).getFirst();
    assertThat(changed.amount()).isEqualTo(Money.of("2600.00"));

    mvc.perform(
            post("/costs/heating/deliveries/" + delivery.id() + "/delete")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("version", String.valueOf(changed.version())))
        .andExpect(redirectedUrl(page()))
        .andExpect(flash().attribute("success", "Lieferung gelöscht."));
    assertThat(fuel.deliveries(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName(
      "F-33: a stock reading with value is recorded; a value on a later reading is refused")
  void recordStockReading() throws Exception {
    mvc.perform(
            post("/costs/heating/stock-readings")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2024-12-31")
                .param("quantity", "9.441")
                .param("capacity", "20.000")
                .param("method", "MESSUNG")
                .param("value", "2.862,23"))
        .andExpect(redirectedUrl(page()))
        .andExpect(flash().attribute("success", "Bestandsablesung gespeichert."));
    assertThat(fuel.stockReadings(propertyId, 2025).getFirst().stockValue())
        .isEqualTo(Money.of("2862.23"));

    mvc.perform(
            post("/costs/heating/stock-readings")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "2025-12-31")
                .param("quantity", "100")
                .param("value", "50"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("ersten Anfangsbestand")));
  }

  @Test
  @DisplayName("3.3.1: management sees the page without edit controls and gets 403 on POST")
  void managementReadOnly() throws Exception {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();

    mvc.perform(get(page()).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(">2.689,53 €<")))
        .andExpect(
            content()
                .string(
                    allOf(
                        not(containsString("Lieferung hinzufügen")),
                        not(containsString("Bestand speichern")),
                        not(containsString("Bearbeiten")))));
    for (String url :
        new String[] {
          "/costs/heating/deliveries",
          "/costs/heating/deliveries/" + delivery.id() + "/delete",
          "/costs/heating/stock-readings"
        }) {
      mvc.perform(
              post(url)
                  .with(csrf())
                  .with(MANAGEMENT)
                  .param("property", String.valueOf(propertyId))
                  .param("year", "2025")
                  .param("version", "0"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  @DisplayName("F-33: a delivery of another property is not changed through this page")
  void otherPropertysDelivery() throws Exception {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();
    long other =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Anderes', 'Teststraße', '2', '12345', 'Teststadt') RETURNING id",
            Long.class);

    mvc.perform(
            post("/costs/heating/deliveries/" + delivery.id() + "/delete")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(other))
                .param("year", "2025")
                .param("version", String.valueOf(delivery.version())))
        .andExpect(flash().attribute("error", "Die Lieferung wurde nicht gefunden."));
    assertThat(fuel.deliveries(propertyId, 2025)).hasSize(1);
  }

  @Test
  @DisplayName("F-33: an unreadable date or year is reported in German, not as an error page")
  void unreadableInput() throws Exception {
    mvc.perform(
            post("/costs/heating/deliveries")
                .with(csrf())
                .with(CLERK)
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("date", "10.03.2025")
                .param("quantity", "10")
                .param("unit", "kg")
                .param("amount", "10"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte ein gültiges Lieferdatum angeben.")));
    mvc.perform(get("/costs/heating?property=" + propertyId + "&year=0").with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischen 2000 und 2100")));
  }

  @Test
  @DisplayName("F-33: an unknown property is reported")
  void unknownProperty() throws Exception {
    mvc.perform(get("/costs/heating?property=-1&year=2025").with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Die Liegenschaft wurde nicht gefunden.")));
  }
}

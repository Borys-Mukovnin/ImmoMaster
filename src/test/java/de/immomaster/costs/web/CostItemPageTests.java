package de.immomaster.costs.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemService;
import de.immomaster.costs.InvoiceData;
import de.immomaster.costs.InvoiceService;
import jakarta.persistence.EntityManager;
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

/** F-31, F-32: cost item and invoice pages. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "CLERK")
class CostItemPageTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired CostItemService items;
  @Autowired InvoiceService invoices;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;
  private long water;
  private long winterService;
  private long key;
  private long item2025;
  private long invoiceId;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Kostenhaus', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    water = costType(2);
    winterService = costType(8);
    key = jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'NHN'", Long.class);
    item2025 =
        items.create(
            propertyId,
            2025,
            new CostItemData(water, key, "Wasser", "Wasser", "Stadtwerke", "V-1", null));
    invoiceId = invoices.create(item2025, invoice("1234.56", 2025, null));
    invoices.create(item2025, invoice("100.00", 2025, null));
  }

  private long costType(int betrkvNumber) {
    return jdbc.queryForObject(
        "SELECT id FROM cost_type WHERE betrkv_number = ?", Long.class, betrkvNumber);
  }

  private static InvoiceData invoice(String amount, int serviceYear, Integer settlementYear) {
    return new InvoiceData(
        LocalDate.of(serviceYear, 12, 31),
        "R-" + amount,
        LocalDate.of(serviceYear, 1, 1),
        LocalDate.of(serviceYear, 12, 31),
        Money.of(amount),
        settlementYear);
  }

  private long version(String table, long id) {
    em.flush();
    return jdbc.queryForObject("SELECT version FROM " + table + " WHERE id = ?", Long.class, id);
  }

  private String itemUrl(long id) {
    return "/costs/items/" + id;
  }

  @Test
  @DisplayName(
      "F-31: the list shows the items of property and year with formatted amounts and total")
  void list() throws Exception {
    mvc.perform(
            get("/costs")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Kostenhaus · Abrechnungsjahr 2025")))
        .andExpect(content().string(containsString("Wasserversorgung")))
        .andExpect(content().string(containsString(">Wasser<")))
        .andExpect(content().string(containsString("NHN – ")))
        .andExpect(content().string(containsString(">1,0<")))
        .andExpect(content().string(containsString(">1.334,56 €<")))
        .andExpect(content().string(containsString("Neue Kostenposition")))
        .andExpect(content().string(containsString("Aus Vorjahr übernehmen")));
    mvc.perform(
            get("/costs")
                .param("property", String.valueOf(propertyId))
                .param("year", "2024")
                .with(CLERK))
        .andExpect(content().string(containsString("Für 2024 sind noch keine Kostenpositionen")))
        .andExpect(content().string(containsString(">0,00 €<")));
  }

  @Test
  @DisplayName("F-31: without a selection the page opens for a property and the current year")
  void defaultSelection() throws Exception {
    mvc.perform(get("/costs").with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Abrechnungsjahr")));
    mvc.perform(get("/costs").param("property", "999999999").with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Liegenschaft wurde nicht gefunden")));
  }

  @Test
  @DisplayName("F-31: a clerk adds a cost item with a German allocation factor")
  void createItem() throws Exception {
    mvc.perform(
            post("/costs/items")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("costTypeId", String.valueOf(winterService))
                .param("allocationKeyId", String.valueOf(key))
                .param("name", "Winterdienst")
                .param("allocationFactor", "0,5")
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrlPattern("/costs/items/*"))
        .andExpect(flash().attribute("success", containsString("Winterdienst")));
    mvc.perform(
            get("/costs")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .with(CLERK))
        .andExpect(content().string(containsString("Winterdienst")))
        .andExpect(content().string(containsString(">0,5<")));
  }

  @Test
  @DisplayName("F-31: missing or unreadable fields are shown as German messages on the form")
  void createItemErrors() throws Exception {
    mvc.perform(
            post("/costs/items")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("costTypeId", String.valueOf(winterService))
                .param("allocationKeyId", String.valueOf(key))
                .param("name", "")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte eine Bezeichnung")));
    mvc.perform(
            post("/costs/items")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .param("costTypeId", String.valueOf(winterService))
                .param("allocationKeyId", String.valueOf(key))
                .param("name", "Winterdienst")
                .param("allocationFactor", "viel")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Umlagefaktor als Zahl")))
        .andExpect(content().string(containsString("value=\"Winterdienst\"")));
  }

  @Test
  @DisplayName("F-31: the item page shows the fields; a change is saved")
  void updateItem() throws Exception {
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"Stadtwerke\"")))
        .andExpect(content().string(containsString("value=\"1,0\"")))
        .andExpect(content().string(containsString("Neuer Beleg")));
    mvc.perform(
            post(itemUrl(item2025))
                .param("costTypeId", String.valueOf(water))
                .param("allocationKeyId", String.valueOf(key))
                .param("name", "Wasser (kalt)")
                .param("allocationFactor", "1")
                .param("version", String.valueOf(version("cost_item", item2025)))
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2025)));
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(content().string(containsString("value=\"Wasser (kalt)\"")));
  }

  @Test
  @DisplayName(
      "F-85: saving an item with an outdated version shows the German note and reload link")
  void updateItemStale() throws Exception {
    mvc.perform(
            post(itemUrl(item2025))
                .param("costTypeId", String.valueOf(water))
                .param("allocationKeyId", String.valueOf(key))
                .param("name", "Wasser")
                .param("version", String.valueOf(version("cost_item", item2025) - 1))
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")))
        .andExpect(content().string(containsString("neu laden")));
  }

  @Test
  @DisplayName("F-31: 'Aus Vorjahr übernehmen' copies the items of the previous year")
  void copyFromPreviousYear() throws Exception {
    mvc.perform(
            post("/costs/copy-previous-year")
                .param("property", String.valueOf(propertyId))
                .param("year", "2026")
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl("/costs?property=" + propertyId + "&year=2026"))
        .andExpect(flash().attribute("success", "1 Position aus 2025 übernommen."));
    mvc.perform(
            get("/costs")
                .param("property", String.valueOf(propertyId))
                .param("year", "2026")
                .with(CLERK))
        .andExpect(content().string(containsString(">Wasser<")))
        .andExpect(content().string(containsString(">0,00 €<")));
    mvc.perform(
            post("/costs/copy-previous-year")
                .param("property", String.valueOf(propertyId))
                .param("year", "2026")
                .with(csrf())
                .with(CLERK))
        .andExpect(flash().attribute("success", containsString("keine neuen Positionen")));
  }

  @Test
  @DisplayName("F-31: an item is ended for its year and the end is taken back")
  void endItem() throws Exception {
    mvc.perform(
            post(itemUrl(item2025) + "/ended")
                .param("ended", "true")
                .param("version", String.valueOf(version("cost_item", item2025)))
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2025)))
        .andExpect(flash().attribute("success", "Kostenposition beendet."));
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(content().string(containsString("Beenden zurücknehmen")))
        .andExpect(content().string(containsString("nicht ins Folgejahr")));
    mvc.perform(
            post(itemUrl(item2025) + "/ended")
                .param("ended", "false")
                .param("version", String.valueOf(version("cost_item", item2025)))
                .with(csrf())
                .with(CLERK))
        .andExpect(flash().attribute("success", "Beenden zurückgenommen."));
  }

  @Test
  @DisplayName("F-31: an item without invoices is deleted; one with invoices is refused")
  void deleteItem() throws Exception {
    long empty =
        items.create(
            propertyId, 2025, new CostItemData(winterService, key, "Leer", null, null, null, null));
    mvc.perform(
            post(itemUrl(empty) + "/delete")
                .param("version", String.valueOf(version("cost_item", empty)))
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl("/costs?property=" + propertyId + "&year=2025"))
        .andExpect(flash().attribute("success", containsString("gelöscht")));
    mvc.perform(
            post(itemUrl(item2025) + "/delete")
                .param("version", String.valueOf(version("cost_item", item2025)))
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2025)))
        .andExpect(flash().attribute("error", containsString("hat Belege")));
  }

  @Test
  @DisplayName("F-32: an invoice with a German amount is added; the item amount is the sum")
  void addInvoice() throws Exception {
    mvc.perform(
            post(itemUrl(item2025) + "/invoices")
                .param("invoiceDate", "2025-07-01")
                .param("invoiceNumber", "R-77")
                .param("serviceFrom", "01.06.2025")
                .param("serviceTo", "2025-06-30")
                .param("amount", "1.000,00 €")
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2025)))
        .andExpect(flash().attribute("success", "Beleg gespeichert."));
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(content().string(containsString("R-77")))
        .andExpect(content().string(containsString("01.06.2025 – 30.06.2025")))
        .andExpect(content().string(containsString(">2.334,56 €<")));
  }

  @Test
  @DisplayName("F-32: a 0-€ invoice is possible")
  void zeroInvoice() throws Exception {
    mvc.perform(
            post(itemUrl(item2025) + "/invoices")
                .param("invoiceDate", "2025-07-01")
                .param("serviceFrom", "2025-06-01")
                .param("serviceTo", "2025-06-30")
                .param("amount", "0")
                .with(csrf())
                .with(CLERK))
        .andExpect(flash().attribute("success", "Beleg gespeichert."));
  }

  @Test
  @DisplayName("E-09: an invoice for last year's service goes to last year's item and says so")
  void invoiceSettlementYear() throws Exception {
    long item2026 =
        items.create(
            propertyId, 2026, new CostItemData(water, key, "Wasser", null, null, null, null));
    mvc.perform(
            post(itemUrl(item2026) + "/invoices")
                .param("invoiceDate", "2026-01-12")
                .param("serviceFrom", "2025-11-01")
                .param("serviceTo", "2025-12-31")
                .param("amount", "50,00")
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2026)))
        .andExpect(flash().attribute("success", containsString("Abrechnungsjahr 2025")))
        .andExpect(flash().attribute("movedToItemId", item2025));
    mvc.perform(
            post(itemUrl(item2026) + "/invoices")
                .param("invoiceDate", "2026-01-12")
                .param("serviceFrom", "2025-11-01")
                .param("serviceTo", "2025-12-31")
                .param("amount", "50,00")
                .param("settlementYear", "2026")
                .with(csrf())
                .with(CLERK))
        .andExpect(flash().attribute("success", "Beleg gespeichert."));
    mvc.perform(get(itemUrl(item2026)).with(CLERK))
        .andExpect(content().string(containsString(">50,00 €<")));
  }

  @Test
  @DisplayName("F-32: the edit form is prefilled, a change is saved and the invoice deleted")
  void editAndDeleteInvoice() throws Exception {
    mvc.perform(get(itemUrl(item2025)).param("invoice", String.valueOf(invoiceId)).with(CLERK))
        .andExpect(content().string(containsString("Beleg bearbeiten")))
        .andExpect(content().string(containsString("value=\"1.234,56\"")))
        .andExpect(content().string(containsString("value=\"2025\"")))
        .andExpect(content().string(containsString("value=\"2025-12-31\"")));
    mvc.perform(
            post(itemUrl(item2025) + "/invoices/" + invoiceId)
                .param("invoiceDate", "2025-12-31")
                .param("serviceFrom", "2025-01-01")
                .param("serviceTo", "2025-12-31")
                .param("amount", "34,56")
                .param("settlementYear", "2025")
                .param("version", String.valueOf(version("invoice", invoiceId)))
                .with(csrf())
                .with(CLERK))
        .andExpect(redirectedUrl(itemUrl(item2025)));
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(content().string(containsString(">134,56 €<")));
    mvc.perform(
            post(itemUrl(item2025) + "/invoices/" + invoiceId + "/delete")
                .param("version", String.valueOf(version("invoice", invoiceId)))
                .with(csrf())
                .with(CLERK))
        .andExpect(flash().attribute("success", "Beleg gelöscht."));
    mvc.perform(get(itemUrl(item2025)).with(CLERK))
        .andExpect(content().string(containsString(">100,00 €<")));
  }

  @Test
  @DisplayName("BR-09: a negative or unreadable amount gets a German message on the form")
  void invalidInvoice() throws Exception {
    mvc.perform(
            post(itemUrl(item2025) + "/invoices")
                .param("invoiceDate", "2025-07-01")
                .param("serviceFrom", "2025-06-01")
                .param("serviceTo", "2025-06-30")
                .param("amount", "-5,00")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Betrag ab 0")))
        .andExpect(content().string(containsString("value=\"-5,00\"")));
    mvc.perform(
            post(itemUrl(item2025) + "/invoices")
                .param("invoiceDate", "2025-07-01")
                .param("serviceFrom", "2025-06-30")
                .param("serviceTo", "2025-06-01")
                .param("amount", "5,00")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("nicht vor dem Beginn")));
  }

  @Test
  @DisplayName("BR-08: changes in a locked year are refused with the German message on the form")
  void lockedYear() throws Exception {
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(2025, 6, 1))));
    mvc.perform(
            post(itemUrl(item2025) + "/invoices")
                .param("invoiceDate", "2025-07-01")
                .param("serviceFrom", "2025-06-01")
                .param("serviceTo", "2025-06-30")
                .param("amount", "5,00")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("freigegebene Abrechnung gesperrt")));
  }

  @Test
  @DisplayName("3.3.1: management reads list and item without edit controls")
  void managementReadOnly() throws Exception {
    mvc.perform(
            get("/costs")
                .param("property", String.valueOf(propertyId))
                .param("year", "2025")
                .with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(">1.334,56 €<")))
        .andExpect(
            content()
                .string(
                    allOf(
                        not(containsString("Neue Kostenposition")),
                        not(containsString("Aus Vorjahr übernehmen")))));
    mvc.perform(get(itemUrl(item2025)).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("disabled")))
        .andExpect(
            content()
                .string(
                    allOf(
                        not(containsString("Neuer Beleg")),
                        not(containsString("Position beenden")),
                        not(containsString(">Speichern<")))));
  }

  @Test
  @DisplayName("3.3.1: management gets 403 on every change")
  void managementForbidden() throws Exception {
    String item = itemUrl(item2025);
    String[] posts = {
      "/costs/items?property=" + propertyId + "&year=2025",
      "/costs/copy-previous-year?property=" + propertyId + "&year=2026",
      item,
      item + "/ended?ended=true&version=0",
      item + "/delete?version=0",
      item + "/invoices",
      item + "/invoices/" + invoiceId,
      item + "/invoices/" + invoiceId + "/delete?version=0"
    };
    for (String url : posts) {
      mvc.perform(post(url).with(csrf()).with(MANAGEMENT)).andExpect(status().isForbidden());
    }
    mvc.perform(get("/costs").with(anonymous())).andExpect(status().is3xxRedirection());
  }
}

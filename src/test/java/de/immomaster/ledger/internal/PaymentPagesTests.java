package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.iban.IbanCipher;
import de.immomaster.ledger.ChargeType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-21, F-22, UC-07: payment entry, clarification list and assignment in the browser. Lease V-A-T20
 * has the T-20 charges of October 2025 (base rent 500, prepayment 150) and the tenant "Mieter20";
 * the other leases are from {@code ledger/payments.sql}. Rolled back.
 */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + PaymentPagesTests.KEY)
@AutoConfigureMockMvc
@Transactional
@Sql({"/ledger/payments.sql", "/ledger/allocation.sql"})
@Import({TestcontainersConfiguration.class, PaymentPagesTests.FixedClock.class})
@WithMockUser(roles = "CLERK") // for the setup; requests set their own user
class PaymentPagesTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String NEW = "/ledger/payments/new";
  private static final String OPEN = "/ledger/payments/open";
  private static final long LEASE = 8121;
  private static final String IBAN = "DE89370400440532013000";
  private static final String IBAN_TWO_LEASES = "DE02120300000000202051";
  private static final Pattern FINGERPRINT =
      Pattern.compile("name=\"fingerprint\" value=\"([^\"]+)\"");

  /** "Today" is 20.10.2025 in Berlin: October is due. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2025-10-20T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired MonthlyChargeService monthlyCharges;
  @Autowired PaymentService payments;
  @Autowired PaymentRepository repository;
  @Autowired PaymentAllocationRepository allocations;
  @Autowired ChargeRepository charges;

  @BeforeEach
  void tenantAndCharges() {
    IbanCipher cipher = IbanCipher.fromBase64(KEY);
    jdbc.update(
        "INSERT INTO person (id, last_name, iban) OVERRIDING SYSTEM VALUE VALUES (8151, 'Mieter20', ?)",
        cipher.encrypt(IBAN));
    jdbc.update("UPDATE person SET iban = ? WHERE id = 8022", cipher.encrypt(IBAN_TWO_LEASES));
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (?, 8151, 'MAIN_TENANT', '2025-10-01')",
        LEASE);
    monthlyCharges.generateFor(LEASE, YearMonth.of(2025, 10));
  }

  @Test
  @DisplayName("F-21/F-22, UC-07, T-20: enter, suggested lease, preview, save, new balance")
  void fullFlow() throws Exception {
    String page = html(mvc.perform(entry("600,00", IBAN, "Miete Oktober")).andReturn());

    assertThat(page).contains("V-A-T20", "Mieter20", "Verrechnungshaus", "IBAN erkannt");
    assertThat(checkedChoice(page)).isEqualTo("8121");
    assertThat(page).contains("Vorauszahlung Betriebskosten", "150,00 €", "450,00 €");
    assertThat(repository.count()).as("the preview saves nothing").isZero();

    MvcResult saved =
        mvc.perform(
                save(entry("600,00", IBAN, "Miete Oktober"), page)
                    .param("choice", "8121")
                    .param("suggested", "8121"))
            .andExpect(redirectedUrl(NEW))
            .andReturn();

    Payment payment = repository.findAll().getFirst();
    assertThat(payment.getLeaseId()).isEqualTo(LEASE);
    assertThat(payment.getAmount()).isEqualTo(Money.of("600"));
    assertThat(payment.getPaymentDate()).isEqualTo(LocalDate.of(2025, 10, 6));
    assertThat(allocated())
        .isEqualTo(
            Map.of(
                ChargeType.PREPAYMENT_OPERATING, Money.of("150"),
                ChargeType.BASE_RENT, Money.of("450")));
    assertThat(saved.getFlashMap().get("success").toString())
        .contains("V-A-T20", "Stand zum 20.10.2025", "Saldo -50,00 €", "Rückstand 50,00 €");
  }

  @Test
  @DisplayName("F-22, UC-07 step 4, T-20: designation 'Kaltmiete' is previewed and saved")
  void designation() throws Exception {
    String page =
        html(mvc.perform(entry("600", IBAN, "").param("designation", "BASE_RENT")).andReturn());
    assertThat(page).contains("500,00 €", "100,00 €");

    mvc.perform(
            save(entry("600", IBAN, "").param("designation", "BASE_RENT"), page)
                .param("choice", "8121")
                .param("suggested", "8121"))
        .andExpect(redirectedUrl(NEW));

    assertThat(allocated())
        .isEqualTo(
            Map.of(
                ChargeType.BASE_RENT, Money.of("500"),
                ChargeType.PREPAYMENT_OPERATING, Money.of("100")));
  }

  @Test
  @DisplayName("F-22, UC-07 3a: the preview shows an overpayment as credit")
  void credit() throws Exception {
    assertThat(html(mvc.perform(entry("727", IBAN, "")).andReturn()))
        .contains("Guthaben", "77,00 €");
  }

  @Test
  @DisplayName("F-22: saving needs the shown preview; a changed amount is previewed again first")
  void changedAfterPreview() throws Exception {
    String page = html(mvc.perform(entry("600", IBAN, "")).andReturn());

    String again =
        html(
            mvc.perform(
                    save(entry("650", IBAN, ""), page)
                        .param("choice", "8121")
                        .param("suggested", "8121"))
                .andExpect(status().isOk())
                .andReturn());

    assertThat(again).contains("Noch nicht gespeichert", "500,00 €");
    assertThat(repository.count()).isZero();
  }

  @Test
  @DisplayName("F-22: a payment recorded meanwhile changes the allocation: previewed again first")
  void otherPaymentMeanwhile() throws Exception {
    String page = html(mvc.perform(entry("600", IBAN, "")).andReturn());
    repository.saveAndFlush(
        new Payment(LocalDate.of(2025, 10, 6), Money.of("100"), null, null, LEASE, null));

    String again =
        html(
            mvc.perform(
                    save(entry("600", IBAN, ""), page)
                        .param("choice", "8121")
                        .param("suggested", "8121"))
                .andExpect(status().isOk())
                .andReturn());

    assertThat(again).contains("Noch nicht gespeichert", "Guthaben");
    assertThat(repository.count()).isEqualTo(1);
  }

  @Test
  @DisplayName("F-21: a search that was typed but not run is not ignored when saving")
  void searchTypedBeforeSaving() throws Exception {
    String page = html(mvc.perform(entry("600", IBAN, "")).andReturn());

    String again =
        html(
            mvc.perform(
                    save(entry("600", IBAN, ""), page)
                        .param("choice", "8121")
                        .param("suggested", "8121")
                        .param("leaseQuery", "V-P-001"))
                .andExpect(status().isOk())
                .andReturn());

    assertThat(again).contains("Noch nicht gespeichert", "V-P-001");
    assertThat(repository.count()).isZero();
  }

  @Test
  @DisplayName("F-21, UC-07 step 2: a lease number in the remittance information is recognised")
  void leaseNumberRecognised() throws Exception {
    String page = html(mvc.perform(entry("600", IBAN, "Miete V-P-003")).andReturn());

    assertThat(page).contains("Vertragsnummer erkannt", "V-P-003").doesNotContain("V-A-T20");
    assertThat(checkedChoice(page)).isEqualTo("8033");
  }

  @Test
  @DisplayName("UC-07 step 5: first rent before the lease starts: balance as of the first day")
  void paidBeforeLeaseStart() throws Exception {
    jdbc.update("UPDATE lease_unit SET valid_from = '2025-12-01' WHERE lease_id = 8031");
    jdbc.update("UPDATE lease_party SET valid_from = '2025-12-01' WHERE lease_id = 8031");
    jdbc.update("UPDATE lease SET start_date = '2025-12-01' WHERE id = 8031");
    String page = html(mvc.perform(entry("600", "", "V-P-001")).andReturn());

    MvcResult saved =
        mvc.perform(
                save(entry("600", "", "V-P-001"), page)
                    .param("choice", "8031")
                    .param("suggested", "8031"))
            .andExpect(redirectedUrl(NEW))
            .andReturn();

    assertThat(saved.getFlashMap().get("success").toString())
        .contains("Stand zum 01.12.2025: Saldo 600,00 €, Rückstand 0,00 €");
  }

  @Test
  @DisplayName("F-21: a corrected IBAN drops the earlier choice instead of keeping the old lease")
  void correctedIban() throws Exception {
    String page =
        html(
            mvc.perform(
                    entry("600", IBAN_TWO_LEASES, "")
                        .param("choice", "8121")
                        .param("suggested", "8121"))
                .andReturn());

    assertThat(page).contains("V-P-002", "V-P-003", "Mehrere Verträge passen");
    assertThat(checkedChoice(page)).as("ambiguous: the clerk chooses").isNull();
    String notSaved =
        html(
            mvc.perform(
                    entry("600", IBAN_TWO_LEASES, "")
                        .param("suggested", "8032,8033")
                        .param("save", "true"))
                .andReturn());
    assertThat(notSaved).contains("Bitte einen Vertrag auswählen");
    assertThat(repository.count()).isZero();
  }

  @Test
  @DisplayName("F-21, UC-07 step 2: the clerk finds another lease by tenant name or lease number")
  void searchLease() throws Exception {
    assertThat(html(mvc.perform(entry("600", "", "").param("leaseQuery", "mieter20")).andReturn()))
        .contains("V-A-T20", "Kein Vertrag über Vertragsnummer oder IBAN erkannt");
    assertThat(html(mvc.perform(entry("600", "", "").param("leaseQuery", "v-p-001")).andReturn()))
        .contains("V-P-001", "Zahler A");
    assertThat(html(mvc.perform(entry("600", "", "").param("leaseQuery", "V-P-009")).andReturn()))
        .as("drafts can't receive payments")
        .contains("Kein Vertrag gefunden");
  }

  @Test
  @DisplayName("F-21: the account page can preselect the lease; a draft or unknown ID is ignored")
  void preselectedLease() throws Exception {
    assertThat(html(mvc.perform(get(NEW).param("leaseId", "8121").with(clerk())).andReturn()))
        .contains("name=\"choice\" value=\"8121\"", "value=\"2025-10-20\"");
    assertThat(
            checkedChoice(
                html(mvc.perform(entry("600", "", "").param("choice", "8121")).andReturn())))
        .isEqualTo("8121");
    for (String id : List.of("8035", "999999", "x")) {
      String page = html(mvc.perform(entry("600", "", "").param("choice", id)).andReturn());
      assertThat(checkedChoice(page)).isEqualTo("open");
    }
  }

  @Test
  @DisplayName("F-21, UC-07 2a: no lease found: stays open, is listed, and is assigned later")
  void openThenAssign() throws Exception {
    String page = html(mvc.perform(entry("600", "", "Miete")).andReturn());
    assertThat(checkedChoice(page)).isEqualTo("open");
    mvc.perform(
            save(entry("600", "", "Miete"), page).param("choice", "open").param("suggested", ""))
        .andExpect(redirectedUrl(NEW));
    Payment payment = repository.findAll().getFirst();
    assertThat(payment.isOpen()).isTrue();

    String assignUrl = "/ledger/payments/" + payment.getId() + "/assign";
    assertThat(html(mvc.perform(get(OPEN).with(clerk())).andReturn()))
        .contains("06.10.2025", "600,00 €", "Miete", assignUrl);
    String form = html(mvc.perform(get(assignUrl).with(clerk())).andReturn());
    assertThat(checkedChoice(form)).isNull();
    assertThat(form).doesNotContain("Offen lassen");

    String preview =
        html(
            mvc.perform(
                    post(assignUrl)
                        .with(csrf())
                        .with(clerk())
                        .param("choice", "8121")
                        .param("suggested", ""))
                .andReturn());
    assertThat(preview).contains("150,00 €", "450,00 €");
    assertThat(payment.isOpen()).as("the preview saves nothing").isTrue();

    MvcResult saved =
        mvc.perform(
                save(post(assignUrl).with(csrf()).with(clerk()), preview)
                    .param("choice", "8121")
                    .param("suggested", "")
                    .param("version", String.valueOf(payment.getVersion())))
            .andExpect(redirectedUrl(OPEN))
            .andReturn();
    assertThat(saved.getFlashMap().get("success").toString()).contains("Rückstand 50,00 €");
    assertThat(repository.findAll().getFirst().getLeaseId()).isEqualTo(LEASE);
    assertThat(html(mvc.perform(get(OPEN).with(clerk())).andReturn()))
        .contains("Keine offenen Zahlungen");
    mvc.perform(get(assignUrl).with(clerk())).andExpect(redirectedUrl(OPEN));
  }

  @Test
  @DisplayName("F-22: the assignment preview keeps designation and order of the open payment")
  void assignPreviewMatchesSaved() throws Exception {
    long open =
        payments.record(
            new PaymentInput(
                LocalDate.of(2025, 10, 6),
                new BigDecimal("550"),
                IBAN,
                null,
                null,
                ChargeType.BASE_RENT));
    payments.record( // same day, recorded later, already assigned
        new PaymentInput(LocalDate.of(2025, 10, 6), new BigDecimal("120"), null, null, LEASE));
    String url = "/ledger/payments/" + open + "/assign";

    String page = html(mvc.perform(get(url).with(clerk())).andReturn());

    // The open payment comes first: base rent 500 by designation, then 50 of the prepayment.
    assertThat(page).contains("500,00 €", ">50,00 €").doesNotContain("Guthaben");
    mvc.perform(
            save(post(url).with(csrf()).with(clerk()), page)
                .param("choice", "8121")
                .param("suggested", "8121")
                .param("version", "0"))
        .andExpect(redirectedUrl(OPEN));
    assertThat(allocations.findByLease(LEASE))
        .filteredOn(a -> a.getPaymentId() == open)
        .extracting(PaymentAllocation::getAmount)
        .containsExactlyInAnyOrder(Money.of("500"), Money.of("50"));
  }

  @Test
  @DisplayName("F-85: assigning with an outdated version is rejected with a German message")
  void assignConflict() throws Exception {
    long id = openPayment();
    String url = "/ledger/payments/" + id + "/assign";
    String page = html(mvc.perform(get(url).with(clerk())).andReturn());
    assertThat(checkedChoice(page)).isEqualTo("8121");

    MvcResult result =
        mvc.perform(
                save(post(url).with(csrf()).with(clerk()), page)
                    .param("choice", "8121")
                    .param("suggested", "8121")
                    .param("version", "99"))
            .andExpect(redirectedUrl(OPEN))
            .andReturn();

    assertThat(result.getFlashMap().get("error").toString()).contains("anderen Benutzer geändert");
    assertThat(repository.findById(id).orElseThrow().isOpen()).isTrue();
  }

  @ParameterizedTest
  @DisplayName("BR-11, T-32: invalid input gives a German field message and keeps the input")
  @CsvSource(
      delimiter = '|',
      value = {
        "paymentDate   | 2025-02-30   | Bitte ein gültiges Datum angeben",
        "paymentDate   | 0025-10-06   | Bitte ein gültiges Datum angeben",
        "paymentDate   | +999999999-12-31 | Bitte ein gültiges Datum angeben",
        "paymentDate   | ''           | Bitte das Zahlungsdatum angeben.",
        "amount        | abc          | Bitte einen Betrag als Zahl angeben",
        "amount        | 600.50       | Bitte einen Betrag als Zahl angeben",
        "amount        | ''           | Bitte einen Betrag angeben.",
        "amount        | 0            | Der Betrag muss größer als 0 sein.",
        "amount        | -5           | Der Betrag muss größer als 0 sein.",
        "amount        | 1,234        | Bitte höchstens 2 Nachkommastellen angeben.",
        "amount        | 9999999999999| Der Betrag ist zu groß.",
        "payerIban     | DE00123      | Bitte eine gültige IBAN angeben",
        "designation   | DEPOSIT      | Bitte eine Zahlungsbestimmung aus der Liste wählen."
      })
  void fieldMessages(String field, String value, String message) throws Exception {
    Map<String, String> fields =
        new TreeMap<>(Map.of("paymentDate", "2025-10-06", "amount", "600", "payerIban", IBAN));
    fields.put(field, value);
    for (boolean saving : List.of(false, true)) {
      MockHttpServletRequestBuilder request = post(NEW).with(csrf()).with(clerk());
      fields.forEach(request::param);
      if (saving) {
        request.param("save", "true");
      }

      String page = html(mvc.perform(request).andExpect(status().isOk()).andReturn());

      assertThat(page).contains(message, "aria-invalid=\"true\"");
      assertThat(page).doesNotContain("Exception", "Failed to convert", "Vorschau der Verrechnung");
      if (!value.isEmpty() && !field.equals("designation")) {
        assertThat(page).contains("value=\"" + value + "\"");
      }
    }
    assertThat(repository.count()).isZero();
  }

  @ParameterizedTest
  @DisplayName("BR-11: amounts in German notation, dates as ISO or German")
  @CsvSource(
      delimiter = '|',
      value = {
        "1.234,56 € | 1.234,56 €",
        "1234,5 | 1.234,50 €",
        "1.234 | 1.234,00 €",
        "1.234,56<nbsp>€ | 1.234,56 €"
      })
  void germanAmounts(String text, String shown) throws Exception {
    String entered = text.replace("<nbsp>", String.valueOf((char) 0xA0));
    MockHttpServletRequestBuilder request =
        post(NEW)
            .with(csrf())
            .with(clerk())
            .param("paymentDate", "6.10.2025")
            .param("amount", entered)
            .param("save", "true");
    String page = html(mvc.perform(request).andReturn());
    mvc.perform(
            save(
                    post(NEW)
                        .with(csrf())
                        .with(clerk())
                        .param("paymentDate", "6.10.2025")
                        .param("amount", entered),
                    page)
                .param("choice", "open"))
        .andExpect(redirectedUrl(NEW));
    Payment payment = repository.findAll().getFirst();
    assertThat(payment.getAmount().format()).isEqualTo(shown);
    assertThat(payment.getPaymentDate()).isEqualTo(LocalDate.of(2025, 10, 6));
  }

  @Test
  @DisplayName("3.3.1: only ADMIN and CLERK record and assign; MANAGEMENT reads the list, masked")
  void permissions() throws Exception {
    long id = openPayment();
    String assignUrl = "/ledger/payments/" + id + "/assign";
    var management = user("m").roles("MANAGEMENT");

    String list = html(mvc.perform(get(OPEN).with(management)).andReturn());
    assertThat(list).contains("DE** … 3000").doesNotContain("DE89", assignUrl, NEW);
    assertThat(html(mvc.perform(get(OPEN).with(clerk())).andReturn()))
        .contains("DE89 3704 0044 0532 0130 00", assignUrl, NEW);

    mvc.perform(get(NEW).with(management)).andExpect(status().isForbidden());
    mvc.perform(post(NEW).with(csrf()).with(management)).andExpect(status().isForbidden());
    mvc.perform(post(NEW).param("save", "true").with(csrf()).with(management))
        .andExpect(status().isForbidden());
    mvc.perform(get(assignUrl).with(management)).andExpect(status().isForbidden());
    mvc.perform(post(assignUrl).with(csrf()).with(management)).andExpect(status().isForbidden());
    mvc.perform(
            post(assignUrl)
                .param("save", "true")
                .param("version", "0")
                .with(csrf())
                .with(management))
        .andExpect(status().isForbidden());
    mvc.perform(get(NEW).with(user("a").roles("ADMIN"))).andExpect(status().isOk());
  }

  private long openPayment() {
    return payments.record(
        new PaymentInput(
            LocalDate.of(2025, 10, 6), new BigDecimal("600"), IBAN, "Miete Oktober", null));
  }

  private static MockHttpServletRequestBuilder entry(
      String amount, String iban, String remittance) {
    return post(NEW)
        .with(csrf())
        .with(clerk())
        .param("paymentDate", "2025-10-06")
        .param("amount", amount)
        .param("payerIban", iban)
        .param("remittanceInfo", remittance);
  }

  /** Presses "save" on a page that was shown before. */
  private static MockHttpServletRequestBuilder save(
      MockHttpServletRequestBuilder request, String shownPage) {
    Matcher matcher = FINGERPRINT.matcher(shownPage);
    assertThat(matcher.find()).as("page shows a preview").isTrue();
    return request.param("save", "true").param("fingerprint", matcher.group(1));
  }

  /** The value of the checked radio button, null if none. */
  private static String checkedChoice(String page) {
    Matcher matcher = Pattern.compile("<input type=\"radio\" name=\"choice\"[^>]*>").matcher(page);
    while (matcher.find()) {
      if (matcher.group().contains("checked")) {
        return matcher.group().replaceAll("(?s).*value=\"([^\"]*)\".*", "$1");
      }
    }
    return null;
  }

  private Map<ChargeType, Money> allocated() {
    Map<ChargeType, Money> result = new TreeMap<>();
    allocations
        .findByLease(LEASE)
        .forEach(a ->
            result.put(
                charges.findById(a.getChargeId()).orElseThrow().getChargeType(), a.getAmount()));
    return result;
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor clerk() {
    return user("c").roles("CLERK");
  }

  private static String html(MvcResult result) throws Exception {
    return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
  }
}

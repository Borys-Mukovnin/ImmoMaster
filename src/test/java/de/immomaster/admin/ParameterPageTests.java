package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.common.text.TextBlocks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** F-84: pages for system parameters and text blocks. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ParameterPageTests {

  private static final String RENTS = "reporting.arrears-warning-monthly-rents";
  private static final String ORDER = "ledger.allocation-order";
  private static final String TIERS = "costs.co2-tiers";
  private static final String INTRO = "settlement.letter.intro";

  @Autowired MockMvc mvc;
  @Autowired SystemParameters parameters;
  @Autowired TextBlocks texts;
  @Autowired JdbcTemplate jdbc;

  private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
    return request.with(user("a").roles("ADMIN"));
  }

  private MockHttpServletRequestBuilder save(String key) {
    Long version =
        jdbc.queryForObject(
            "SELECT version FROM system_parameter WHERE param_key = ?", Long.class, key);
    return admin(post("/admin/parameters/" + key))
        .with(csrf())
        .param("version", String.valueOf(version));
  }

  @Test
  @DisplayName("F-84: the admin page links to both lists; they show description and value")
  void lists() throws Exception {
    mvc.perform(admin(get("/admin")))
        .andExpect(content().string(containsString("href=\"/admin/parameters\"")))
        .andExpect(content().string(containsString("href=\"/admin/text-blocks\"")));
    mvc.perform(admin(get("/admin/parameters")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("settlement.deadline-months")))
        .andExpect(content().string(containsString("12 Monate")))
        .andExpect(content().string(containsString("Abrechnungsfrist nach Ende")))
        .andExpect(content().string(containsString("ab 52 kg/m²: 95 %")));
    mvc.perform(admin(get("/admin/text-blocks")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(INTRO)))
        .andExpect(content().string(containsString("anbei erhalten Sie die Abrechnung")));
  }

  @Test
  @DisplayName("F-84: the form accepts a German decimal comma and stores a dot")
  void decimalComma() throws Exception {
    mvc.perform(save(RENTS).param("value", "1,5"))
        .andExpect(redirectedUrl("/admin/parameters"))
        .andExpect(flash().attributeExists("success"));
    assertThat(parameters.getString(RENTS)).isEqualTo("1.5");
    mvc.perform(admin(get("/admin/parameters/" + RENTS)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"1,5\"")));
  }

  @Test
  @DisplayName("F-84: an invalid value is rejected with a German message and stays in the form")
  void invalidNumber() throws Exception {
    mvc.perform(save(RENTS).param("value", "viel"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Ungültiger Wert")))
        .andExpect(content().string(containsString("value=\"viel\"")));
    assertThat(parameters.getString(RENTS)).isEqualTo("1");
  }

  @Test
  @DisplayName("F-84/E-03: the allocation order is chosen per position")
  void allocationOrder() throws Exception {
    mvc.perform(admin(get("/admin/parameters/" + ORDER)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("5. Stelle")))
        .andExpect(content().string(containsString("Vorauszahlung Heizkosten")));
    mvc.perform(
            save(ORDER)
                .param(
                    "order",
                    "BASE_RENT",
                    "ADDITIONAL_RENT",
                    "PREPAYMENT_OPERATING",
                    "PREPAYMENT_HEATING",
                    "PREPAYMENT_UTILITIES"))
        .andExpect(redirectedUrl("/admin/parameters"));
    assertThat(parameters.getList(ORDER)).startsWith("BASE_RENT", "ADDITIONAL_RENT").hasSize(5);

    mvc.perform(
            save(ORDER)
                .param(
                    "order",
                    "BASE_RENT",
                    "BASE_RENT",
                    "PREPAYMENT_OPERATING",
                    "PREPAYMENT_HEATING",
                    "PREPAYMENT_UTILITIES"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("genau einmal")));
    assertThat(parameters.getList(ORDER)).startsWith("BASE_RENT", "ADDITIONAL_RENT");
  }

  @Test
  @DisplayName("F-84/R-09: CO2 tiers are edited in rows; empty rows are ignored")
  void co2Tiers() throws Exception {
    mvc.perform(admin(get("/admin/parameters/" + TIERS)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("name=\"tiers[12].percent\"")));
    mvc.perform(
            save(TIERS)
                .param("tiers[0].lowerBound", "0")
                .param("tiers[0].percent", "0")
                .param("tiers[1].lowerBound", "")
                .param("tiers[1].percent", "")
                .param("tiers[2].lowerBound", "12,5")
                .param("tiers[2].percent", "10"))
        .andExpect(redirectedUrl("/admin/parameters"));
    assertThat(parameters.getString(TIERS)).isEqualTo("0:0,12.5:10");

    mvc.perform(
            save(TIERS)
                .param("tiers[0].lowerBound", "0")
                .param("tiers[0].percent", "0")
                .param("tiers[1].lowerBound", "20")
                .param("tiers[1].percent", "120"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Stufe 2: Der Vermieteranteil")))
        .andExpect(content().string(containsString("value=\"120\"")));
    assertThat(parameters.getString(TIERS)).isEqualTo("0:0,12.5:10");
  }

  @Test
  @DisplayName("F-84: a text is edited with its placeholders listed; unknown ones are rejected")
  void textBlock() throws Exception {
    mvc.perform(admin(get("/admin/text-blocks/" + INTRO)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("{Zeitraum}</code>")));
    Long version =
        jdbc.queryForObject(
            "SELECT version FROM text_block WHERE block_key = ?", Long.class, INTRO);
    mvc.perform(
            admin(post("/admin/text-blocks/" + INTRO))
                .with(csrf())
                .param("version", String.valueOf(version))
                .param("content", "Hallo {Name}"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Unbekannter Platzhalter: {Name}")))
        .andExpect(content().string(containsString("Hallo {Name}</textarea>")));
    mvc.perform(
            admin(post("/admin/text-blocks/" + INTRO))
                .with(csrf())
                .param("version", String.valueOf(version))
                .param("content", "Zeile 1\r\nZeile 2 {Jahr}"))
        .andExpect(redirectedUrl("/admin/text-blocks"));
    assertThat(texts.get(INTRO)).isEqualTo("Zeile 1\nZeile 2 {Jahr}");
  }

  @Test
  @DisplayName("F-85: a stale version shows the common hint and a reload link")
  void staleVersion() throws Exception {
    mvc.perform(
            admin(post("/admin/parameters/" + RENTS))
                .with(csrf())
                .param("version", "999")
                .param("value", "2"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE)))
        .andExpect(content().string(containsString("Aktuellen Stand neu laden")));
    mvc.perform(
            admin(post("/admin/text-blocks/" + INTRO))
                .with(csrf())
                .param("version", "999")
                .param("content", "Neu"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE)))
        .andExpect(content().string(containsString("Aktuellen Stand neu laden")));
    assertThat(parameters.getString(RENTS)).isEqualTo("1");
  }

  @Test
  @DisplayName("F-84: unknown keys and missing versions lead to a German message, not to an error")
  void unreadableRequests() throws Exception {
    mvc.perform(admin(get("/admin/parameters/no.such-key")))
        .andExpect(redirectedUrl("/admin/parameters"))
        .andExpect(flash().attribute("error", "Der Systemparameter wurde nicht gefunden."));
    mvc.perform(admin(get("/admin/text-blocks/no.such-key")))
        .andExpect(redirectedUrl("/admin/text-blocks"))
        .andExpect(flash().attribute("error", "Der Textbaustein wurde nicht gefunden."));
    mvc.perform(admin(post("/admin/parameters/" + RENTS)).with(csrf()).param("value", "2"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("konnten nicht gelesen werden")));
    mvc.perform(admin(post("/admin/text-blocks/" + INTRO)).with(csrf()).param("content", "Neu"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("konnten nicht gelesen werden")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLERK", "MANAGEMENT"})
  @DisplayName("F-84: clerk and management get 403 on the parameter and text pages")
  void forbidden(String role) throws Exception {
    for (String path :
        new String[] {
          "/admin/parameters",
          "/admin/parameters/" + RENTS,
          "/admin/text-blocks",
          "/admin/text-blocks/" + INTRO
        }) {
      mvc.perform(get(path).with(user("x").roles(role))).andExpect(status().isForbidden());
    }
    mvc.perform(
            post("/admin/parameters/" + RENTS)
                .with(csrf())
                .with(user("x").roles(role))
                .param("version", "0")
                .param("value", "2"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/admin/text-blocks/" + INTRO)
                .with(csrf())
                .with(user("x").roles(role))
                .param("version", "0")
                .param("content", "Neu"))
        .andExpect(status().isForbidden());
    assertThat(parameters.getString(RENTS)).isEqualTo("1");
  }
}

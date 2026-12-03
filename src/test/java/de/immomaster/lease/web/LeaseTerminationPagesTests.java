package de.immomaster.lease.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.period.SettlementLock;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** F-13, UC-06: the form „Kündigung erfassen“ and the status on the detail page. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/termination.sql")
class LeaseTerminationPagesTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long LEASE = 7931;
  private static final long DRAFT = 7933;

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  /** The form with receipt 05.04.2027 by the tenant; {@code overrides} as name, value pairs. */
  private MockHttpServletRequestBuilder submit(String... overrides) {
    Map<String, String> params = new LinkedHashMap<>();
    params.put(
        "version",
        String.valueOf(
            jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, LEASE)));
    params.put("receivedOn", "2027-04-05");
    params.put("terminatedBy", "TENANT");
    params.put("endDate", "");
    for (int i = 0; i < overrides.length; i += 2) {
      params.put(overrides[i], overrides[i + 1]);
    }
    MockHttpServletRequestBuilder request =
        post("/leases/{id}/termination", LEASE).with(CLERK).with(csrf());
    params.forEach(request::param);
    return request;
  }

  @Test
  @DisplayName("UC-06: clerks get the termination button and the form")
  void form() throws Exception {
    mvc.perform(get("/leases/{id}", LEASE).with(CLERK))
        .andExpect(
            content()
                .string(allOf(containsString("Kündigung erfassen</a>"), containsString("aktiv"))));
    mvc.perform(get("/leases/{id}/termination", LEASE).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Zugang der Kündigung"),
                        containsString("Kündigender"),
                        containsString("Vermieter"),
                        containsString("Vertragsende vorschlagen"))));
  }

  @Test
  @DisplayName("F-13: management sees the status but may not record a termination")
  void managementReadOnly() throws Exception {
    mvc.perform(get("/leases/{id}", LEASE).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(containsString("Status"), not(containsString("Kündigung erfassen")))));
    mvc.perform(get("/leases/{id}/termination", LEASE).with(MANAGEMENT))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("F-13: a draft has no termination form")
  void draft() throws Exception {
    mvc.perform(get("/leases/{id}/termination", DRAFT).with(CLERK))
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("F-13: „Vertragsende vorschlagen“ fills in the end date by § 573c BGB")
  void propose() throws Exception {
    mvc.perform(submit("action", "propose", "endDate", "kaputt"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Vertragsende 31.07.2027"),
                        containsString("nach dem 3. Werktag (03.04.2027)"),
                        containsString("value=\"2027-07-31\""))));
  }

  @Test
  @DisplayName("F-13: an empty end date saves the proposal; the detail page shows the termination")
  void saveProposal() throws Exception {
    mvc.perform(submit())
        .andExpect(redirectedUrl("/leases/" + LEASE))
        .andExpect(
            flash().attribute("success", "Kündigung erfasst. Der Vertrag endet am 31.07.2027."));
    mvc.perform(get("/leases/{id}", LEASE).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("durch Mieter, Zugang am 05.04.2027, zum 31.07.2027"),
                        containsString("Kündigung ändern</a>"))));
  }

  @Test
  @DisplayName("F-13: an overridden end date is saved")
  void saveOverride() throws Exception {
    mvc.perform(submit("endDate", "2027-08-31"))
        .andExpect(redirectedUrl("/leases/" + LEASE))
        .andExpect(
            flash().attribute("success", "Kündigung erfasst. Der Vertrag endet am 31.08.2027."));
  }

  @Test
  @DisplayName("F-13, BR-11: missing party and an end before the receipt are shown in the form")
  void errors() throws Exception {
    mvc.perform(submit("terminatedBy", ""))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte angeben, wer gekündigt hat.")));
    mvc.perform(submit("endDate", "2027-04-01"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("nicht vor dem Zugang der Kündigung")));
  }
}

package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * F-81: the CSV exports of the reports end up in the audit log, not only as published events. The
 * audit log stores events after the commit of the publishing transaction, so the export must
 * publish inside one. Real services, no transaction in the test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ExportAuditIntegrationTests {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("F-81: dashboard, cashflow and arrears exports are stored in the audit log")
  void exportsAreStored() throws Exception {
    mvc.perform(get("/dashboard/export?referenceDate=2093-04-17").with(user("e1").roles("CLERK")))
        .andExpect(status().isOk());
    mvc.perform(get("/reporting/cashflow/export?year=2097").with(user("e2").roles("MANAGEMENT")))
        .andExpect(status().isOk());
    mvc.perform(
            get("/reporting/arrears/export?referenceDate=2093-04-18")
                .with(user("e3").roles("ADMIN")))
        .andExpect(status().isOk());

    awaitOne("DashboardFigures", "referenceDate", "2093-04-17");
    awaitOne("CashflowReport", "year", "2097");
    awaitOne("ArrearsList", "referenceDate", "2093-04-18");
  }

  private void awaitOne(String objectType, String key, String value) {
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() ->
            assertThat(
                    jdbc.queryForObject(
                        "SELECT count(*) FROM audit_log WHERE action = 'EXPORT_CREATED'"
                            + " AND object_type = ? AND details->>? = ?",
                        Long.class,
                        objectType,
                        key,
                        value))
                .isEqualTo(1L));
  }
}

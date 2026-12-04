package de.immomaster.admin.internal.parameter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.DeletionTestData;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** F-84: maintenance of the system parameters against a real database; rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(username = "boss", roles = "ADMIN")
class SystemParameterServiceTests {

  private static final String KEY = "settlement.deadline-warning-months";

  @Autowired SystemParameterService service;
  @Autowired SystemParameters port;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  private ParameterView parameter(String key) {
    return service.findByKey(key).orElseThrow();
  }

  private List<AuditEvent> audit() {
    return events.stream(AuditEvent.class)
        .filter(e -> e.action().equals(SystemParameterService.AUDIT_ACTION))
        .toList();
  }

  @Test
  @DisplayName("F-84: every seeded parameter has a rule and passes its own validation unchanged")
  void seededParametersAreValid() {
    List<ParameterView> all = service.findAll();
    assertThat(all).hasSizeGreaterThanOrEqualTo(12);
    assertThat(all)
        .allSatisfy(p -> {
          assertThat(p.type()).as(p.key()).isNotEqualTo(ParameterType.READ_ONLY);
          assertThat(ParameterRules.find(p.key()).orElseThrow().normalize(p.value()))
              .as(p.key())
              .isEqualTo(p.value());
        });
  }

  @Test
  @DisplayName("F-84: a change is visible through the port at once and audited with both values")
  void changes() {
    ParameterView before = parameter(KEY);
    service.update(KEY, " 4 ", before.version());

    assertThat(port.getInt(KEY)).isEqualTo(4);
    assertThat(parameter(KEY).version()).isGreaterThan(before.version());
    assertThat(
            jdbc.queryForObject(
                "SELECT modified_by FROM system_parameter WHERE param_key = ?", String.class, KEY))
        .isEqualTo("boss");
    assertThat(audit())
        .singleElement()
        .satisfies(e -> {
          assertThat(e.objectId()).isEqualTo(KEY);
          assertThat(e.actor()).isEqualTo("boss");
          assertThat(e.details()).containsEntry("from", before.value()).containsEntry("to", "4");
        });
  }

  @Test
  @DisplayName("F-84: saving the same value changes nothing and writes no audit entry")
  void sameValue() {
    ParameterView before = parameter(KEY);
    service.update(KEY, before.value(), before.version());
    assertThat(parameter(KEY).version()).isEqualTo(before.version());
    assertThat(audit()).isEmpty();
  }

  @Test
  @DisplayName("F-84: an invalid value is rejected and the stored value stays")
  void invalidValue() {
    ParameterView before = parameter(KEY);
    assertThatThrownBy(() -> service.update(KEY, "99", before.version()))
        .isInstanceOf(BusinessException.class);
    assertThat(port.getString(KEY)).isEqualTo(before.value());
    assertThat(audit()).isEmpty();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "costs.co2-tiers | 0:0,12:50",
        "ledger.allocation-order | BASE_RENT,ADDITIONAL_RENT,PREPAYMENT_OPERATING,"
            + "PREPAYMENT_HEATING,PREPAYMENT_UTILITIES"
      })
  @DisplayName("F-84/2.3.3: settlement input cannot change while a settlement is only calculated")
  void calculatedSettlementBlocksItsInput(String key, String value) {
    DeletionTestData data = new DeletionTestData(jdbc);
    long propertyId = data.property("Haus Parameter");
    data.period(propertyId, 2025, "CALCULATED", null);
    ParameterView before = parameter(key);

    assertThatThrownBy(() -> service.update(key, value, before.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Haus Parameter 2025");
    assertThat(port.getString(key)).isEqualTo(before.value());
    // other parameters are not settlement input
    service.update(KEY, "4", parameter(KEY).version());
  }

  @Test
  @DisplayName("F-84/2.3.3: an open settlement does not block its input, it is calculated later")
  void openSettlementDoesNotBlock() {
    DeletionTestData data = new DeletionTestData(jdbc);
    data.period(data.property("Haus Offen"), 2025, "OPEN", null);
    service.update("costs.co2-tiers", "0:0,12:50", parameter("costs.co2-tiers").version());
    assertThat(port.getString("costs.co2-tiers")).isEqualTo("0:0,12:50");
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    long version = parameter(KEY).version();
    service.update(KEY, "4", version);
    assertThatThrownBy(() -> service.update(KEY, "5", version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(port.getInt(KEY)).isEqualTo(4);
  }

  @Test
  @DisplayName("F-84: unknown keys cannot be added, parameters without a rule cannot be changed")
  void fixedKeys() {
    assertThatThrownBy(() -> service.update("admin.unknown", "1", 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
    jdbc.update(
        "INSERT INTO system_parameter (param_key, param_value) VALUES ('admin.no-rule', 'x')");
    assertThat(parameter("admin.no-rule").type()).isEqualTo(ParameterType.READ_ONLY);
    assertThatThrownBy(() -> service.update("admin.no-rule", "y", 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht geändert werden");
  }

  @Test
  @DisplayName("F-84: a broken stored value is shown as it is and can be corrected")
  void brokenStoredValue() {
    jdbc.update("UPDATE system_parameter SET param_value = 'kaputt' WHERE param_key = ?", KEY);
    ParameterView broken = parameter(KEY);
    assertThat(broken.displayValue()).isEqualTo("kaputt");
    service.update(KEY, "3", broken.version());
    assertThat(port.getInt(KEY)).isEqualTo(3);
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-84: only administrators may read or change parameters in the service")
  void adminOnly() {
    assertThatThrownBy(() -> service.findAll()).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.update(KEY, "4", 0)).isInstanceOf(AccessDeniedException.class);
  }
}

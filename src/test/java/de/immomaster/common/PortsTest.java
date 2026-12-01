package de.immomaster.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.common.text.TextBlocks;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PortsTest {

  private static final LocalDate DAY = LocalDate.of(2025, 6, 1);

  @Test
  @DisplayName("F-46: assertNotLocked rejects changes in a released period")
  void settlementLockAssertions() {
    SettlementLock locked =
        new SettlementLock() {
          @Override
          public boolean isLocked(long propertyId, LocalDate date) {
            return propertyId == 1;
          }

          @Override
          public boolean isLocked(long propertyId, DateRange range) {
            return propertyId == 1;
          }
        };
    assertThatThrownBy(() -> locked.assertNotLocked(1, DAY))
        .isInstanceOf(SettlementPeriodLockedException.class)
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gesperrt");
    assertThatThrownBy(() -> locked.assertNotLocked(1, DateRange.ofYear(2025)))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatCode(() -> locked.assertNotLocked(2, DAY)).doesNotThrowAnyException();
    assertThatCode(() -> locked.assertNotLocked(2, DateRange.from(DAY))).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("SettlementLock.none() never locks")
  void settlementLockNone() {
    SettlementLock none = SettlementLock.none();
    assertThat(none.isLocked(1, DAY)).isFalse();
    assertThat(none.isLocked(1, DateRange.ofYear(2025))).isFalse();
  }

  @Test
  @DisplayName("F-84: system parameters are parsed into typed values")
  void systemParameters() {
    SystemParameters params =
        SystemParameters.of(
            Map.of(
                "settlement.deadline-months", " 12 ",
                "test.rate", "0.19",
                "ledger.allocation-order", "PREPAYMENT_OPERATING, BASE_RENT,,",
                "test.text", "abc"));
    assertThat(params.getInt("settlement.deadline-months")).isEqualTo(12);
    assertThat(params.getDecimal("test.rate")).isEqualByComparingTo("0.19");
    assertThat(params.getList("ledger.allocation-order"))
        .containsExactly("PREPAYMENT_OPERATING", "BASE_RENT");
    assertThat(params.getString("test.text")).isEqualTo("abc");
    assertThat(params.find("missing")).isEmpty();
    assertThatThrownBy(() -> params.getString("missing"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("missing");
    assertThatThrownBy(() -> params.getInt("test.text")).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> params.getDecimal("test.text"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("F-84: text blocks are looked up by key")
  void textBlocks() {
    TextBlocks blocks = TextBlocks.of(Map.of("settlement.letter.intro", "Sehr geehrte Damen"));
    assertThat(blocks.get("settlement.letter.intro")).isEqualTo("Sehr geehrte Damen");
    assertThat(blocks.find("x")).isEmpty();
    assertThatThrownBy(() -> blocks.get("x")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("F-81: audit events validate the action and keep details immutable")
  void auditEvent() {
    AuditEvent event = AuditEvent.of("SETTLEMENT_RELEASED", "Settlement", 42L, "clerk");
    assertThat(event.objectId()).isEqualTo("42");
    assertThat(event.actor()).isEqualTo("clerk");
    assertThat(event.details()).isEmpty();
    assertThat(event.occurredAt()).isBeforeOrEqualTo(Instant.now());

    AuditEvent withDetails = event.withDetails(Map.of("year", "2025"));
    assertThat(withDetails.details()).containsEntry("year", "2025");
    assertThat(event.details()).isEmpty();
    assertThatThrownBy(() -> withDetails.details().put("x", "y"))
        .isInstanceOf(UnsupportedOperationException.class);

    assertThat(AuditEvent.of("LOGIN_FAILED", null, null, null).objectId()).isNull();
    assertThat(new AuditEvent("X", null, null, null, Instant.now(), null).details()).isEmpty();
    assertThatThrownBy(() -> AuditEvent.of(" ", null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AuditEvent.of(null, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> AuditEvent.of("A".repeat(51), null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("BusinessException keeps message and cause")
  void businessException() {
    IllegalStateException cause = new IllegalStateException("x");
    BusinessException ex = new BusinessException("Nicht erlaubt", cause);
    assertThat(ex).hasMessage("Nicht erlaubt").hasCause(cause);
  }
}

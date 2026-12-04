package de.immomaster.admin.internal.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.error.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

  @Test
  @DisplayName("F-80: password policy: at least 12 characters")
  void minimumLength() {
    assertThat(PasswordPolicy.violation(null)).contains("mindestens 12");
    assertThat(PasswordPolicy.violation("x".repeat(11))).contains("mindestens 12");
    assertThat(PasswordPolicy.violation("x".repeat(12))).isNull();
    assertThatThrownBy(() -> PasswordPolicy.check("kurz")).isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("F-80: password policy: at most 72 bytes because of BCrypt")
  void maximumBytes() {
    assertThat(PasswordPolicy.violation("x".repeat(72))).isNull();
    assertThat(PasswordPolicy.violation("x".repeat(73))).contains("zu lang");
    assertThat(PasswordPolicy.violation("ä".repeat(36))).isNull(); // 72 bytes in UTF-8
    assertThat(PasswordPolicy.violation("ä".repeat(37))).contains("zu lang");
  }
}

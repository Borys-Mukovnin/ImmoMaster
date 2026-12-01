package de.immomaster.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RoleTest {

  @Test
  @DisplayName("E-13: exactly three roles with German labels")
  void hasThreeRolesWithGermanLabels() {
    assertThat(Role.values()).containsExactly(Role.ADMIN, Role.CLERK, Role.MANAGEMENT);
    assertThat(Role.CLERK.label()).isEqualTo("Sachbearbeitung");
    assertThat(Role.MANAGEMENT.label()).isEqualTo("Geschäftsführung");
  }

  @Test
  @DisplayName("E-13: authority uses the ROLE_ prefix expected by hasRole()")
  void authorityHasRolePrefix() {
    assertThat(Role.ADMIN.authority()).isEqualTo("ROLE_ADMIN");
  }
}

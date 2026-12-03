package de.immomaster.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.security.NamedPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.authentication.TestingAuthenticationToken;

class LayoutUserTest {

  @ParameterizedTest
  @CsvSource({
    "S. Muster, SM",
    "Anna Maria Beispiel, AB",
    "Administrator, A",
    "özil, Ö",
    "'  Max   Muster ', MM"
  })
  @DisplayName("3.5: initials come from the first and last word of the display name")
  void initials(String name, String initials) {
    NamedPrincipal principal = () -> name;

    LayoutUser user =
        LayoutUser.of(new TestingAuthenticationToken(principal, null, "ROLE_MANAGEMENT"));

    assertThat(user).isEqualTo(new LayoutUser(name, initials, "Geschäftsführung"));
  }

  @Test
  @DisplayName("3.5: without a display name the login is shown, without a known role no label")
  void fallsBackToLogin() {
    LayoutUser user = LayoutUser.of(new TestingAuthenticationToken("login", null, "ROLE_OTHER"));

    assertThat(user).isEqualTo(new LayoutUser("login", "L", ""));
  }
}

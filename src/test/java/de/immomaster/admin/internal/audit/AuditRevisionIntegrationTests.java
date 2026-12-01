package de.immomaster.admin.internal.audit;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.hibernate.envers.AuditReaderFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F-81: Envers writes the acting user into {@code revinfo}. Uses Envers' own revision creation
 * ({@code getCurrentRevision(..., persist = true)}), which runs the same listener as a change to
 * any {@code @Audited} entity, so no test-only entity and table are needed.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditRevisionIntegrationTests {

  @Autowired EntityManager entityManager;
  @Autowired TransactionTemplate transactions;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("F-81: revision written by an authenticated user stores that user's login")
  void storesActingUser() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "clerk1", null, List.of(new SimpleGrantedAuthority("ROLE_CLERK"))));

    int rev = writeRevision();

    assertThat(usernameOf(rev)).isEqualTo("clerk1");
    assertThat(timestampOf(rev)).isPositive();
  }

  @Test
  @DisplayName("F-81: revision written without authentication is attributed to system")
  void storesSystemWithoutAuthentication() {
    int rev = writeRevision();

    assertThat(usernameOf(rev)).isEqualTo(AuditRevision.SYSTEM_USER);
  }

  private int writeRevision() {
    return transactions.execute(status ->
        AuditReaderFactory.get(entityManager)
            .getCurrentRevision(AuditRevision.class, true)
            .getId());
  }

  private String usernameOf(int rev) {
    return jdbc.queryForObject("SELECT username FROM revinfo WHERE rev = ?", String.class, rev);
  }

  private long timestampOf(int rev) {
    return jdbc.queryForObject("SELECT revtstmp FROM revinfo WHERE rev = ?", Long.class, rev);
  }
}

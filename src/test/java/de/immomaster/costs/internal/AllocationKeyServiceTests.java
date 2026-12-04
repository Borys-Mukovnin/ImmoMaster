package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationKeyService;
import de.immomaster.costs.AllocationKeySummary;
import de.immomaster.costs.AllocationMethod;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

/** Allocation key texts against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "ADMIN")
class AllocationKeyServiceTests {

  @Autowired AllocationKeyService allocationKeys;
  @Autowired EntityManager em;

  private AllocationKeySummary mse() {
    return allocationKeys.findByCode("MSE").orElseThrow();
  }

  @Test
  @DisplayName("E-19: lists the seeded keys ordered by code with their descriptions")
  void listsSeededKeys() {
    assertThat(allocationKeys.findAll())
        .extracting(AllocationKeySummary::code)
        .containsExactly("AGT", "AWE", "FEST", "MSE", "NHN", "PNZ", "WVZ");
    assertThat(mse().allocationMethod()).isEqualTo(AllocationMethod.MSE);
    assertThat(mse().description()).startsWith("Je angefangene 15 m²");
    assertThat(allocationKeys.findByCode("XYZ")).isEmpty();
  }

  @Test
  @DisplayName("E-19: admin edits name and description; the API returns the stored texts")
  void editsTexts() {
    AllocationKeySummary before = mse();
    allocationKeys.update(
        before.id(),
        "  MSE – Mischschlüssel Fläche/Personen ",
        " Je angefangene 15 m² Wohnfläche ein Anteil plus je Person ein Anteil ",
        before.version());
    em.flush();
    em.clear();

    AllocationKeySummary after = mse();
    assertThat(after.name()).isEqualTo("MSE – Mischschlüssel Fläche/Personen");
    assertThat(after.description())
        .isEqualTo("Je angefangene 15 m² Wohnfläche ein Anteil plus je Person ein Anteil");
    assertThat(after.code()).isEqualTo("MSE");
    assertThat(after.allocationMethod()).isEqualTo(AllocationMethod.MSE);
    assertThat(after.version()).isGreaterThan(before.version());
    assertThat(allocationKeys.findById(before.id())).contains(after);
  }

  @Test
  @DisplayName("E-19: a blank description is stored as none")
  void blankDescription() {
    AllocationKeySummary before = mse();
    allocationKeys.update(before.id(), before.name(), "   ", before.version());
    em.flush();
    em.clear();
    assertThat(mse().description()).isNull();
  }

  @Test
  @DisplayName("E-19: name is required and limited to 200, description to 1000 characters")
  void validation() {
    AllocationKeySummary key = mse();
    assertThatThrownBy(() -> allocationKeys.update(key.id(), " ", null, key.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Bezeichnung");
    assertThatThrownBy(() -> allocationKeys.update(key.id(), "x".repeat(201), null, key.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("200 Zeichen");
    assertThatThrownBy(
            () -> allocationKeys.update(key.id(), "Name", "x".repeat(1001), key.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("1000 Zeichen");
    allocationKeys.update(key.id(), "x".repeat(200), "x".repeat(1000), key.version());
  }

  @Test
  @DisplayName("E-19: an unknown key is rejected with a German message")
  void unknownKey() {
    assertThatThrownBy(() -> allocationKeys.update(999_999L, "Name", null, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    AllocationKeySummary key = mse();
    assertThatThrownBy(() -> allocationKeys.update(key.id(), "Name", null, key.version() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("E-19: a clerk may read but not edit")
  void clerkReadOnly() {
    AllocationKeySummary key = mse();
    assertThatThrownBy(() -> allocationKeys.update(key.id(), "Name", null, key.version()))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("E-19: management may read but not edit")
  void managementReadOnly() {
    AllocationKeySummary key = mse();
    assertThatThrownBy(() -> allocationKeys.update(key.id(), "Name", null, key.version()))
        .isInstanceOf(AccessDeniedException.class);
  }
}

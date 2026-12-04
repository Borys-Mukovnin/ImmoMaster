package de.immomaster.admin.internal.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.text.TextBlocks;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** F-84: maintenance of the letter texts against a real database; rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(username = "boss", roles = "ADMIN")
class TextBlockServiceTests {

  private static final String INTRO = "settlement.letter.intro";
  private static final String CLOSING = "settlement.letter.closing";

  @Autowired TextBlockService service;
  @Autowired TextBlocks port;
  @Autowired ApplicationEvents events;

  private TextBlockView block(String key) {
    return service.findByKey(key).orElseThrow();
  }

  private List<AuditEvent> audit() {
    return events.stream(AuditEvent.class)
        .filter(e -> e.action().equals(TextBlockService.AUDIT_ACTION))
        .toList();
  }

  private void assertRejected(String key, String content, String message) {
    long version = block(key).version();
    assertThatThrownBy(() -> service.update(key, content, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining(message);
  }

  @Test
  @DisplayName("F-84: every seeded text passes its own validation unchanged")
  void seededTextsAreValid() {
    assertThat(service.findAll()).hasSizeGreaterThanOrEqualTo(6);
    assertThat(service.findAll())
        .allSatisfy(b ->
            assertThat(TextBlockRules.normalize(b.content(), b.placeholders()))
                .as(b.key())
                .isEqualTo(b.content()));
  }

  @Test
  @DisplayName("F-84: a multi-line text is visible through the port at once and audited")
  void changes() {
    TextBlockView before = block(INTRO);
    service.update(INTRO, "Zeitraum {Zeitraum}\r\n\r\nfür {Einheit}\r\n", before.version());

    assertThat(port.get(INTRO)).isEqualTo("Zeitraum {Zeitraum}\n\nfür {Einheit}");
    assertThat(audit())
        .singleElement()
        .satisfies(e -> {
          assertThat(e.objectId()).isEqualTo(INTRO);
          assertThat(e.actor()).isEqualTo("boss");
          assertThat(e.details())
              .containsEntry("from", before.content())
              .containsEntry("to", "Zeitraum {Zeitraum}\n\nfür {Einheit}");
        });
  }

  @Test
  @DisplayName("F-84: saving the same text changes nothing and writes no audit entry")
  void sameText() {
    TextBlockView before = block(INTRO);
    service.update(INTRO, before.content(), before.version());
    assertThat(block(INTRO).version()).isEqualTo(before.version());
    assertThat(audit()).isEmpty();
  }

  @Test
  @DisplayName("F-84: unknown placeholders are rejected; the message lists the allowed ones")
  void unknownPlaceholders() {
    assertThat(block(INTRO).placeholders())
        .containsExactly("{Zeitraum}", "{Jahr}", "{Objektanschrift}", "{Einheit}");
    assertRejected(INTRO, "Betrag {Betrag}", "Unbekannter Platzhalter: {Betrag}. Erlaubt sind");
    assertRejected(INTRO, "im {jahr}", "{jahr}");
    assertRejected(INTRO, "im { Jahr }", "{ Jahr }");
    assertRejected(CLOSING, "im {Jahr}", "keine Platzhalter möglich");
  }

  @Test
  @DisplayName("F-84: single braces, empty or too long texts and control characters are rejected")
  void invalidTexts() {
    assertRejected(INTRO, "im {Jahr", "geschweifte Klammer");
    assertRejected(INTRO, "im {{Jahr}}", "geschweifte Klammer");
    assertRejected(INTRO, " \r\n ", "Bitte einen Text angeben");
    assertRejected(INTRO, null, "Bitte einen Text angeben");
    assertRejected(INTRO, "x".repeat(TextBlockService.MAX_LENGTH + 1), "höchstens 4000 Zeichen");
    assertRejected(INTRO, "a" + (char) 1 + "b", "Steuerzeichen");
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    long version = block(CLOSING).version();
    service.update(CLOSING, "Neu", version);
    assertThatThrownBy(() -> service.update(CLOSING, "Anders", version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(port.get(CLOSING)).isEqualTo("Neu");
  }

  @Test
  @DisplayName("F-84: unknown text blocks cannot be added")
  void fixedKeys() {
    assertThatThrownBy(() -> service.update("settlement.letter.unknown", "Text", 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-84: only administrators may read or change texts in the service")
  void adminOnly() {
    assertThatThrownBy(() -> service.findAll()).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.update(INTRO, "Neu", 0))
        .isInstanceOf(AccessDeniedException.class);
  }
}

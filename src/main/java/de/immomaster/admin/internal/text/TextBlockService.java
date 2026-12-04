package de.immomaster.admin.internal.text;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintenance of the letter texts (F-84, E-19, UC-14) by the administrator. Keys are fixed. {@link
 * TextBlocksAdapter} reads the table on every call, so the next letter uses the new text (NF-14).
 */
@Service
@Transactional(readOnly = true)
@PreAuthorize("hasRole('ADMIN')")
public class TextBlockService {

  /** Action of the audit entries. */
  public static final String AUDIT_ACTION = "TEXT_BLOCK_CHANGED";

  /** Maximum length of a text. */
  public static final int MAX_LENGTH = TextBlockRules.MAX_LENGTH;

  private final TextBlockRepository blocks;
  private final ApplicationEventPublisher events;

  TextBlockService(TextBlockRepository blocks, ApplicationEventPublisher events) {
    this.blocks = blocks;
    this.events = events;
  }

  /**
   * Returns all text blocks ordered by key.
   *
   * @return the text blocks
   */
  public List<TextBlockView> findAll() {
    return blocks.findAllByOrderByKeyAsc().stream().map(TextBlockService::view).toList();
  }

  /**
   * Returns one text block.
   *
   * @param key the block key
   * @return the text block, or empty if it does not exist
   */
  public Optional<TextBlockView> findByKey(String key) {
    return blocks.findByKey(key).map(TextBlockService::view);
  }

  /**
   * Changes a text and writes an audit entry with the old and new text (F-81). Saving the current
   * text again changes nothing.
   *
   * @param key the block key
   * @param content the new text; only the placeholders of the block are allowed
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the block does not exist or the text is not
   *     allowed
   * @throws OptimisticLockingFailureException if the text was changed in the meantime
   */
  @Transactional
  public void update(String key, String content, long expectedVersion) {
    TextBlock block =
        blocks
            .findByKey(key)
            .orElseThrow(() -> new BusinessException("Der Textbaustein wurde nicht gefunden."));
    String newContent =
        TextBlockRules.normalize(content, TextBlockRules.placeholders(block.getDescription()));
    if (block.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("text block " + key + " was changed meanwhile");
    }
    String oldContent = block.getContent();
    if (newContent.equals(oldContent)) {
      return;
    }
    String actor = SecurityContextHolder.getContext().getAuthentication().getName();
    block.changeContent(newContent, Instant.now(), actor);
    blocks.flush();
    events.publishEvent(
        AuditEvent.of(AUDIT_ACTION, "TextBlock", key, actor)
            .withDetails(Map.of("from", oldContent, "to", newContent)));
  }

  private static TextBlockView view(TextBlock block) {
    return new TextBlockView(
        block.getKey(),
        block.getDescription(),
        block.getContent(),
        TextBlockRules.placeholders(block.getDescription()),
        block.getVersion());
  }
}

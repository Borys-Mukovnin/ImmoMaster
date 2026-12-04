package de.immomaster.admin.internal.text;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Text block of a letter (F-84). Blocks are created by migrations only; the administrator changes
 * the text. The description names the allowed placeholders.
 */
@Entity
@Table(name = "text_block")
class TextBlock {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "block_key", nullable = false, length = 100, updatable = false)
  private String key;

  @Column(name = "content", nullable = false)
  private String content;

  @Column(name = "description", length = 1000, updatable = false)
  private String description;

  @Column(name = "modified_at")
  private Instant modifiedAt;

  @Column(name = "modified_by", length = 100)
  private String modifiedBy;

  /** Optimistic locking (F-85). */
  @Version private long version;

  protected TextBlock() {}

  void changeContent(String newContent, Instant now, String user) {
    this.content = newContent;
    this.modifiedAt = now;
    this.modifiedBy = user;
  }

  String getKey() {
    return key;
  }

  String getContent() {
    return content;
  }

  String getDescription() {
    return description;
  }

  long getVersion() {
    return version;
  }
}

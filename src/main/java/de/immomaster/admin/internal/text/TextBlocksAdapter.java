package de.immomaster.admin.internal.text;

import de.immomaster.common.text.TextBlocks;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Implements the {@link TextBlocks} port on admin's table {@code text_block} (F-84).
 *
 * <p>Every call reads the table, without a cache, so a text the administrator changes is used in
 * the next letter. Placeholders like <code>{Betrag}</code> are returned as they are; the using
 * module fills them in.
 */
@Component
class TextBlocksAdapter implements TextBlocks {

  private final JdbcTemplate jdbc;

  TextBlocksAdapter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Looks up the stored text of a block.
   *
   * @param key the block key, e.g. {@code "settlement.letter.intro"}
   * @return the stored text, or empty if no block has this key
   */
  @Override
  public Optional<String> find(String key) {
    List<String> contents =
        jdbc.queryForList("SELECT content FROM text_block WHERE block_key = ?", String.class, key);
    return contents.stream().findFirst();
  }
}

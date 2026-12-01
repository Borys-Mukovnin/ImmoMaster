package de.immomaster.common.text;

import java.util.Map;
import java.util.Optional;

/**
 * Port: text blocks for letters maintained by the administrator (F-84), e.g. the introduction of
 * the operating-cost settlement letter. Implemented by admin (table {@code text_block}); used by
 * settlement and document. Tests can use {@link #of(Map)}.
 */
public interface TextBlocks {

  /**
   * Looks up a text block.
   *
   * @param key the block key, e.g. {@code "settlement.letter.intro"}
   * @return the text, or empty if the block does not exist
   */
  Optional<String> find(String key);

  /**
   * Returns a required text block.
   *
   * @param key the block key
   * @return the text
   * @throws IllegalStateException if the block does not exist
   */
  default String get(String key) {
    return find(key).orElseThrow(() -> new IllegalStateException("Text block missing: " + key));
  }

  /**
   * Returns fixed text blocks, for tests of the using modules.
   *
   * @param blocks the texts by key
   * @return text blocks backed by a copy of the map
   */
  static TextBlocks of(Map<String, String> blocks) {
    Map<String, String> copy = Map.copyOf(blocks);
    return key -> Optional.ofNullable(copy.get(key));
  }
}

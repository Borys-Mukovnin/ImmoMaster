package de.immomaster.admin.internal.text;

import java.util.List;

/**
 * A text block for the administration pages (F-84).
 *
 * @param key the fixed key, e.g. {@code settlement.letter.intro}
 * @param description the German description, may be null
 * @param content the text
 * @param placeholders the allowed placeholders with braces, e.g. <code>{Betrag}</code>
 * @param version the optimistic-lock version, to send back when changing (F-85)
 */
public record TextBlockView(
    String key, String description, String content, List<String> placeholders, long version) {}

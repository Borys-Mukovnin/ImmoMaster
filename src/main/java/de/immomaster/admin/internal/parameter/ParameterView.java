package de.immomaster.admin.internal.parameter;

/**
 * A system parameter for the administration pages (F-84).
 *
 * @param key the fixed key, e.g. {@code settlement.deadline-months}
 * @param description the German description, may be null
 * @param value the stored value (dot as decimal separator)
 * @param displayValue the value as German text, e.g. "12 Monate"
 * @param type how the value is edited
 * @param hint the allowed values as German text, empty if read-only
 * @param version the optimistic-lock version, to send back when changing (F-85)
 */
public record ParameterView(
    String key,
    String description,
    String value,
    String displayValue,
    ParameterType type,
    String hint,
    long version) {}

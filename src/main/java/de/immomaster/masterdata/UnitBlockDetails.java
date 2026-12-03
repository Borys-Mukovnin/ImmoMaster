package de.immomaster.masterdata;

/**
 * A block of a rental unit with all its fields, for editing (F-02).
 *
 * @param id the block
 * @param data the fields
 * @param version pass it back when saving, so a change by someone else is noticed (F-85)
 */
public record UnitBlockDetails(Long id, UnitBlockData data, long version) {}

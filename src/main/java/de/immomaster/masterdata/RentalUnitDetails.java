package de.immomaster.masterdata;

import java.util.List;

/**
 * A rental unit with all its fields, for editing (F-02).
 *
 * @param id the unit
 * @param propertyId the property it belongs to
 * @param data the fields
 * @param blocks its blocks ordered by start date, each with its own version
 * @param version pass it back when saving, so a change by someone else is noticed (F-85)
 */
public record RentalUnitDetails(
    Long id, Long propertyId, RentalUnitData data, List<UnitBlockDetails> blocks, long version) {

  public RentalUnitDetails {
    blocks = List.copyOf(blocks);
  }
}

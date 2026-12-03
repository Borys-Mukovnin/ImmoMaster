package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.UnitType;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The list of rental units across properties of the browser pages (F-02, 3.5). */
@Service
public class RentalUnitListService {

  /** Entries per page (3.5). */
  public static final int PAGE_SIZE = 25;

  private final RentalUnitRepository units;
  private final PropertyRepository properties;

  RentalUnitListService(RentalUnitRepository units, PropertyRepository properties) {
    this.units = units;
    this.properties = properties;
  }

  /**
   * Returns one page of the list.
   *
   * @param propertyId only units of this property; {@code null} for all properties
   * @param type only units of this type; {@code null} for all types
   * @param query part of code, location or property name, ignoring case; blank finds every unit
   * @param page the page, starting at 0; empty after the last one
   */
  @Transactional(readOnly = true)
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  public Page<RentalUnitListRow> list(
      Long propertyId,
      UnitType type,
      String query,
      RentalUnitListColumn column,
      boolean ascending,
      int page) {
    Map<Long, Property> byId =
        properties.findAll().stream()
            .collect(Collectors.toMap(Property::getId, Function.identity()));
    List<RentalUnitListRow> rows =
        units.findAll().stream()
            .filter(u -> propertyId == null || propertyId.equals(u.getPropertyId()))
            .filter(u -> type == null || type == u.getUnitType())
            .map(u -> u.toListRow(byId.get(u.getPropertyId())))
            .filter(r -> ListSorting.matches(query, r.code(), r.location(), r.propertyName()))
            .sorted(column.order(ascending))
            .toList();
    return ListSorting.page(rows, page, PAGE_SIZE);
  }
}

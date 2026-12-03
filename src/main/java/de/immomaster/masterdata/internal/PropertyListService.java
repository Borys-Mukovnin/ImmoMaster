package de.immomaster.masterdata.internal;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The property list of the browser pages (F-01, 3.5). */
@Service
public class PropertyListService {

  /** Entries per page (3.5). */
  public static final int PAGE_SIZE = 25;

  /** Which properties the list shows. */
  public enum StatusFilter {
    ACTIVE,
    INACTIVE,
    ALL;

    /** The filter for a request parameter; ACTIVE for a missing or unknown value. */
    public static StatusFilter parse(String param) {
      for (StatusFilter filter : values()) {
        if (filter.name().equalsIgnoreCase(param)) {
          return filter;
        }
      }
      return ACTIVE;
    }

    boolean accepts(boolean active) {
      return this == ALL || active == (this == ACTIVE);
    }
  }

  private final PropertyRepository properties;
  private final RentalUnitRepository units;

  PropertyListService(PropertyRepository properties, RentalUnitRepository units) {
    this.properties = properties;
    this.units = units;
  }

  /**
   * Returns one page of the list.
   *
   * @param query part of code, name or address, ignoring case; blank finds every property
   * @param status active, deactivated or all properties
   * @param page the page, starting at 0; empty after the last one
   */
  @Transactional(readOnly = true)
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  public Page<PropertyListRow> list(
      String query, StatusFilter status, PropertyListColumn column, boolean ascending, int page) {
    Map<Long, UnitStatistics> statistics =
        units.statisticsByProperty().stream()
            .collect(Collectors.toMap(UnitStatistics::propertyId, Function.identity()));
    List<PropertyListRow> rows =
        properties.findAll().stream()
            .filter(p -> status.accepts(p.isActive()))
            .map(p -> p.toListRow(statistics.get(p.getId())))
            .filter(r -> ListSorting.matches(query, r.code(), r.name(), r.address()))
            .sorted(column.order(ascending))
            .toList();
    return ListSorting.page(rows, page, PAGE_SIZE);
  }
}

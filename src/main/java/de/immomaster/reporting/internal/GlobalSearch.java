package de.immomaster.reporting.internal;

import de.immomaster.lease.LeaseService;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The global search of the header (3.5): persons by name, leases by number, units by code. Only
 * through the public APIs of masterdata and lease, so no SQL across module tables (overview §3).
 * Shows no IBAN, so MANAGEMENT sees nothing that would have to be masked (3.3.1).
 */
// DECISION PENDING #272: placement in reporting as proposed on the issue, until the architecture
// owner confirms it.
@Service
public class GlobalSearch {

  /**
   * Hits per kind. If there are more, the page links to the person or unit list, which shows all of
   * them 25 per page (3.5).
   */
  public static final int MAX_HITS = 25;

  private final PersonService persons;
  private final LeaseService leases;
  private final RentalUnitService units;
  private final PropertyService properties;

  GlobalSearch(
      PersonService persons,
      LeaseService leases,
      RentalUnitService units,
      PropertyService properties) {
    this.persons = persons;
    this.leases = leases;
    this.units = units;
    this.properties = properties;
  }

  /**
   * A hit.
   *
   * @param label what is shown, e.g. the name or the lease number
   * @param detail more context, e.g. the property of a unit; may be null
   * @param url the page of the hit
   */
  public record Hit(String label, String detail, String url) {}

  /**
   * Hits of one kind.
   *
   * @param hits at most {@link #MAX_HITS}
   * @param more whether there were more
   */
  public record Hits(List<Hit> hits, boolean more) {

    static Hits of(List<Hit> found) {
      return new Hits(found.stream().limit(MAX_HITS).toList(), found.size() > MAX_HITS);
    }

    public boolean isEmpty() {
      return hits.isEmpty();
    }
  }

  /**
   * What was found.
   *
   * @param persons persons whose name contains the text
   * @param leases the lease with this number
   * @param units units whose code contains the text
   */
  public record Result(Hits persons, Hits leases, Hits units) {

    public boolean isEmpty() {
      return persons.isEmpty() && leases.isEmpty() && units.isEmpty();
    }
  }

  /**
   * Searches persons, leases and units.
   *
   * @param query the text; blank finds nothing
   * @return the hits, each kind at most {@link #MAX_HITS}
   */
  @Transactional(readOnly = true)
  public Result search(String query) {
    String text = query == null ? "" : query.strip();
    if (text.isEmpty()) {
      return new Result(Hits.of(List.of()), Hits.of(List.of()), Hits.of(List.of()));
    }
    List<Hit> personHits =
        persons.search(text, MAX_HITS + 1).stream()
            .map(p -> new Hit(p.displayName(), null, "/persons/" + p.id()))
            .toList();
    Map<Long, String> propertyNames =
        properties.findAll().stream()
            .collect(Collectors.toMap(PropertySummary::id, PropertySummary::name));
    List<Hit> leaseHits =
        leases
            .findByLeaseNumber(text)
            .map(l ->
                new Hit(
                    l.leaseNumber(),
                    l.propertyId() == null ? null : propertyNames.get(l.propertyId()),
                    "/leases/" + l.id()))
            .stream()
            .toList();
    List<Hit> unitHits =
        units.searchByCode(text, MAX_HITS + 1).stream()
            .map(u -> new Hit(u.code(), propertyNames.get(u.propertyId()), "/units/" + u.id()))
            .toList();
    return new Result(Hits.of(personHits), Hits.of(leaseHits), Hits.of(unitHits));
  }
}

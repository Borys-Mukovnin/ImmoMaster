package de.immomaster.reporting.internal;

import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertService;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Collects the alerts of all {@link AlertSource} beans. */
@Service
class AlertServiceImpl implements AlertService {

  /** Most severe level first, then by property (none last); stable, so source order stays. */
  static final Comparator<Alert> ORDER =
      Comparator.comparing((Alert a) -> a.level().ordinal())
          .reversed()
          .thenComparing(Alert::propertyId, Comparator.nullsLast(Comparator.naturalOrder()));

  private final List<AlertSource> sources;

  AlertServiceImpl(List<AlertSource> sources) {
    this.sources = List.copyOf(sources);
  }

  @Override
  @Transactional(readOnly = true)
  public List<Alert> openAlerts(Long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    return sources.stream()
        .flatMap(source -> source.alerts(propertyId, referenceDate).stream())
        .sorted(ORDER)
        .toList();
  }
}

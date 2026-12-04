package de.immomaster.admin.internal.parameter;

import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.ChargeType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * E-03: the order in which payments settle the rent components of a month, as comma-separated
 * {@link ChargeType} names. Each rent component occurs exactly once; the settlement balance is not
 * part of the order and always comes last.
 */
final class AllocationOrderRule implements ParameterRule {

  /** The five rent components with their German names, in the E-03 default order. */
  static final Map<ChargeType, String> COMPONENTS;

  static {
    Map<ChargeType, String> labels = new LinkedHashMap<>();
    labels.put(ChargeType.PREPAYMENT_OPERATING, "Vorauszahlung Betriebskosten");
    labels.put(ChargeType.PREPAYMENT_HEATING, "Vorauszahlung Heizkosten");
    labels.put(ChargeType.PREPAYMENT_UTILITIES, "Vorauszahlung Hausstrom/Wasser");
    labels.put(ChargeType.ADDITIONAL_RENT, "Zusatzmiete");
    labels.put(ChargeType.BASE_RENT, "Kaltmiete");
    COMPONENTS = Collections.unmodifiableMap(labels);
  }

  @Override
  public ParameterType type() {
    return ParameterType.ALLOCATION_ORDER;
  }

  @Override
  public String hint() {
    return "Jeder der fünf Mietbestandteile muss genau einmal vorkommen";
  }

  @Override
  public String normalize(String value) {
    List<ChargeType> order = new ArrayList<>();
    for (String name : (value == null ? "" : value).split(",", -1)) {
      ChargeType type =
          COMPONENTS.keySet().stream()
              .filter(component -> component.name().equals(name.strip()))
              .findFirst()
              .orElseThrow(this::invalid);
      order.add(type);
    }
    if (order.size() != COMPONENTS.size() || !order.containsAll(COMPONENTS.keySet())) {
      throw invalid();
    }
    return order.stream().map(ChargeType::name).collect(Collectors.joining(","));
  }

  @Override
  public String display(String value) {
    return Arrays.stream(value.split(","))
        .map(name -> COMPONENTS.get(ChargeType.valueOf(name)))
        .collect(Collectors.joining(" → "));
  }

  private BusinessException invalid() {
    return new BusinessException("Ungültige Tilgungsreihenfolge. " + hint() + ".");
  }
}

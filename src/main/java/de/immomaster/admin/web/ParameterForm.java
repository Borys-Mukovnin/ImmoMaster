package de.immomaster.admin.web;

import de.immomaster.admin.internal.parameter.ParameterType;
import de.immomaster.admin.internal.parameter.ParameterView;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Form-backing object of a system parameter (F-84). Depending on the {@link ParameterType}, the
 * value is one number, the list of rent components or the rows of the CO2 tier table. Numbers are
 * entered with a German decimal comma and stored with a dot. The service validates the result.
 */
public class ParameterForm {

  private static final int EMPTY_TIERS = 3;

  private String value;
  private List<String> order = new ArrayList<>();
  private List<Tier> tiers = new ArrayList<>();
  private Long version;

  /** Fills the form with the stored value. */
  static ParameterForm of(ParameterView parameter) {
    ParameterForm form = new ParameterForm();
    form.version = parameter.version();
    switch (parameter.type()) {
      case NUMBER -> form.value = german(parameter.value());
      case ALLOCATION_ORDER -> {
        for (String name : parameter.value().split(",")) {
          form.order.add(name.strip());
        }
      }
      case CO2_TIERS -> {
        for (String entry : parameter.value().split(",")) {
          String[] parts = entry.split(":", 2);
          form.tiers.add(
              new Tier(german(parts[0].strip()), parts.length < 2 ? "" : german(parts[1].strip())));
        }
      }
      case READ_ONLY -> form.value = parameter.value();
    }
    return form;
  }

  /** The input in the stored format; empty rows of the tier table are left out. */
  String toStoredValue(ParameterType type) {
    return switch (type) {
      case NUMBER -> stored(value);
      case ALLOCATION_ORDER -> String.join(",", order);
      case CO2_TIERS ->
          tiers.stream()
              .filter(tier -> !tier.isEmpty())
              .map(tier -> stored(tier.getLowerBound()) + ":" + stored(tier.getPercent()))
              .collect(Collectors.joining(","));
      case READ_ONLY -> value;
    };
  }

  /** Offers empty rows at the end, to add tiers without JavaScript. */
  void addEmptyTiers() {
    tiers.removeIf(Tier::isEmpty);
    for (int i = 0; i < EMPTY_TIERS; i++) {
      tiers.add(new Tier("", ""));
    }
  }

  private static String german(String number) {
    return number.replace('.', ',');
  }

  private static String stored(String input) {
    return input == null ? "" : input.strip().replace(',', '.');
  }

  public String getValue() {
    return value;
  }

  public void setValue(String value) {
    this.value = value;
  }

  public List<String> getOrder() {
    return order;
  }

  public void setOrder(List<String> order) {
    this.order = order;
  }

  public List<Tier> getTiers() {
    return tiers;
  }

  public void setTiers(List<Tier> tiers) {
    this.tiers = tiers;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  /** A row of the CO2 tier table. */
  public static class Tier {

    private String lowerBound;
    private String percent;

    public Tier() {}

    Tier(String lowerBound, String percent) {
      this.lowerBound = lowerBound;
      this.percent = percent;
    }

    boolean isEmpty() {
      return (lowerBound == null || lowerBound.isBlank()) && (percent == null || percent.isBlank());
    }

    public String getLowerBound() {
      return lowerBound;
    }

    public void setLowerBound(String lowerBound) {
      this.lowerBound = lowerBound;
    }

    public String getPercent() {
      return percent;
    }

    public void setPercent(String percent) {
      this.percent = percent;
    }
  }
}

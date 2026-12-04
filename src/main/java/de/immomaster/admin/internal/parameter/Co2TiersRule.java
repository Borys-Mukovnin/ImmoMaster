package de.immomaster.admin.internal.parameter;

import de.immomaster.common.error.BusinessException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * R-09: the CO2 tier table as {@code lowerBound:percent} entries separated by commas, lower bound
 * in kg CO2 per m² and year, percent = landlord share. The lower bounds start at 0 and ascend.
 */
final class Co2TiersRule implements ParameterRule {

  static final int MAX_TIERS = 20;

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final int DECIMALS = 2;

  private record Tier(BigDecimal lowerBound, BigDecimal percent) {}

  @Override
  public ParameterType type() {
    return ParameterType.CO2_TIERS;
  }

  @Override
  public String hint() {
    return "Die Untergrenzen beginnen bei 0 und steigen an, der Vermieteranteil liegt zwischen 0"
        + " und 100 %, höchstens "
        + MAX_TIERS
        + " Stufen";
  }

  @Override
  public String normalize(String value) {
    String[] entries = (value == null ? "" : value).split(",", -1);
    if (entries.length > MAX_TIERS) {
      throw new BusinessException("Es sind höchstens " + MAX_TIERS + " Stufen möglich.");
    }
    List<Tier> tiers = new ArrayList<>();
    for (String entry : entries) {
      tiers.add(parse(entry, tiers.size() + 1, tiers.isEmpty() ? null : tiers.getLast()));
    }
    return tiers.stream()
        .map(t -> Numbers.stored(t.lowerBound()) + ":" + Numbers.stored(t.percent()))
        .collect(Collectors.joining(","));
  }

  private static Tier parse(String entry, int number, Tier previous) {
    String[] parts = entry.split(":", -1);
    if (parts.length != 2) {
      throw invalid(number, "Bitte Untergrenze und Vermieteranteil angeben.");
    }
    BigDecimal lowerBound =
        Numbers.parse(parts[0], DECIMALS)
            .orElseThrow(() ->
                invalid(
                    number,
                    "Die Untergrenze muss eine Zahl ab 0 mit höchstens 2 Nachkommastellen sein."));
    BigDecimal percent =
        Numbers.parse(parts[1], DECIMALS)
            .filter(p -> p.compareTo(HUNDRED) <= 0)
            .orElseThrow(() ->
                invalid(
                    number,
                    "Der Vermieteranteil muss eine Zahl von 0 bis 100 mit höchstens 2"
                        + " Nachkommastellen sein."));
    if (previous == null && lowerBound.signum() != 0) {
      throw invalid(number, "Die erste Untergrenze muss 0 sein.");
    }
    if (previous != null && lowerBound.compareTo(previous.lowerBound()) <= 0) {
      throw invalid(number, "Die Untergrenze muss größer sein als die der Stufe davor.");
    }
    return new Tier(lowerBound, percent);
  }

  @Override
  public String display(String value) {
    return Arrays.stream(value.split(","))
        .map(entry -> entry.replace('.', ',').split(":"))
        .map(parts -> "ab " + parts[0] + " kg/m²: " + parts[1] + " %")
        .collect(Collectors.joining("; "));
  }

  private static BusinessException invalid(int number, String reason) {
    return new BusinessException("Stufe " + number + ": " + reason);
  }
}

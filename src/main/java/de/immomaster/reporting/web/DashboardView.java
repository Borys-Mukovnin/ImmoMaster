package de.immomaster.reporting.web;

import de.immomaster.common.Money;
import de.immomaster.masterdata.UnitType;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.DashboardFigures;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns the dashboard figures and alerts into German display text (spec 3.5: TT.MM.JJJJ, amounts
 * with 2 decimals and €, no technical error values) and into the CSV export.
 */
final class DashboardView {

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DecimalFormatSymbols GERMAN =
      DecimalFormatSymbols.getInstance(Locale.GERMANY);

  /** Order and German singular/plural of the non-residential units in the area tile. */
  private static final Map<UnitType, String[]> OTHER_UNITS =
      Map.of(
          UnitType.PARKING_SPACE, new String[] {"Stellplatz", "Stellplätze"},
          UnitType.GARAGE, new String[] {"Garage", "Garagen"},
          UnitType.STORAGE, new String[] {"Speicher/Keller", "Speicher/Keller"},
          UnitType.OTHER, new String[] {"sonstige Einheit", "sonstige Einheiten"});

  private static final List<UnitType> OTHER_UNIT_ORDER =
      List.of(UnitType.PARKING_SPACE, UnitType.GARAGE, UnitType.STORAGE, UnitType.OTHER);

  private DashboardView() {}

  /** One KPI tile of figure 7. */
  record Tile(String label, String value, String detail) {}

  /** One alert banner of figure 7. */
  record Banner(
      String cssClass,
      String symbol,
      String levelLabel,
      String title,
      String message,
      String link,
      String linkText) {}

  /** The six KPI tiles of figure 7, in its order. */
  static List<Tile> tiles(DashboardFigures f) {
    return List.of(
        new Tile("Mietverträge", Integer.toString(f.activeLeases()), occupancyDetail(f)),
        new Tile(
            "Personen", Integer.toString(f.persons()), "in " + f.activeLeases() + " Mietparteien"),
        new Tile("Wohnfläche", area(f.rentedArea()) + " m²", areaDetail(f)),
        new Tile(
            "Kaltmiete",
            f.baseRent().format(),
            "pro Monat · " + f.baseRentProjection().format() + " / Jahr"),
        new Tile(
            "Warmmiete",
            f.grossRent().format(),
            "pro Monat · inkl. "
                + f.additionalRent().format()
                + " Zusatz, "
                + f.prepayments().format()
                + " VZ"),
        new Tile(
            "Ø Kaltmiete",
            f.averageBaseRentPerSquareMetre() == null
                ? "–"
                : decimal(f.averageBaseRentPerSquareMetre(), "#,##0.00") + " €/m²",
            "über alle Wohnungen"));
  }

  /** Banners in the order of the alerts (already sorted by level). */
  static List<Banner> banners(List<Alert> alerts) {
    return alerts.stream().map(DashboardView::banner).toList();
  }

  /**
   * The level is shown by colour, a symbol and its label (icons of docs/design; WCAG 1.4.1: colour
   * is not the only cue).
   */
  private static Banner banner(Alert alert) {
    String cssClass =
        switch (alert.level()) {
          case CRITICAL -> "alert-danger";
          case WARNING -> "alert-warning";
          case INFO -> "alert-info";
        };
    String symbol =
        switch (alert.level()) {
          case CRITICAL -> "icon-circle-x";
          case WARNING -> "icon-triangle-alert";
          case INFO -> "icon-info";
        };
    return new Banner(
        cssClass,
        symbol,
        alert.level().label(),
        alert.title(),
        alert.message(),
        alert.link(),
        alert.linkText());
  }

  private static String occupancyDetail(DashboardFigures f) {
    if (f.unitCount() == 0) {
      return "keine Einheiten im Bestand";
    }
    if (f.vacantUnitCount() == 0) {
      return "alle Wohnungen vermietet";
    }
    return "Leerstand "
        + percent(f.vacancyRateByArea())
        + " Fläche · "
        + percent(f.vacancyRateByUnits())
        + " Einheiten";
  }

  private static String areaDetail(DashboardFigures f) {
    List<String> parts = new ArrayList<>();
    for (UnitType type : OTHER_UNIT_ORDER) {
      int count = f.rentedUnitsByType().getOrDefault(type, 0);
      if (count > 0) {
        String[] names = OTHER_UNITS.get(type);
        parts.add(count + " " + (count == 1 ? names[0] : names[1]));
      }
    }
    String total = "von " + area(f.totalArea()) + " m²";
    return parts.isEmpty() ? total : total + " · + " + String.join(", ", parts);
  }

  /**
   * The key figures as CSV for Excel: {@code ;}-separated, German decimal comma, no thousands
   * separator, so Excel reads the values as numbers. The caller adds the UTF-8 BOM.
   */
  static String csv(DashboardFigures f, String scopeName, LocalDate referenceDate) {
    List<String[]> rows = new ArrayList<>();
    rows.add(new String[] {"Liegenschaft", csvText(scopeName), ""});
    rows.add(new String[] {"Stichtag", GERMAN_DATE.format(referenceDate), ""});
    rows.add(new String[] {"Kennzahl", "Wert", "Einheit"});
    rows.add(new String[] {"Aktive Mietverträge", Integer.toString(f.activeLeases()), ""});
    rows.add(new String[] {"Personen", Integer.toString(f.persons()), ""});
    rows.add(new String[] {"Wohnfläche im Bestand", plain(f.totalArea(), 2), "m²"});
    rows.add(new String[] {"Vermietete Wohnfläche", plain(f.rentedArea(), 2), "m²"});
    rows.add(new String[] {"Leerstandsquote Fläche", plainPercent(f.vacancyRateByArea()), "%"});
    rows.add(new String[] {"Einheiten im Bestand", Integer.toString(f.unitCount()), ""});
    rows.add(new String[] {"Leere Einheiten", Integer.toString(f.vacantUnitCount()), ""});
    rows.add(new String[] {"Leerstandsquote Einheiten", plainPercent(f.vacancyRateByUnits()), "%"});
    rows.add(new String[] {"Kaltmiete", plain(f.baseRent()), "€/Monat"});
    rows.add(new String[] {"Zusatzmiete", plain(f.additionalRent()), "€/Monat"});
    rows.add(new String[] {"Vorauszahlungen", plain(f.prepayments()), "€/Monat"});
    rows.add(new String[] {"Warmmiete", plain(f.grossRent()), "€/Monat"});
    rows.add(
        new String[] {
          "Ø Kaltmiete je m²",
          f.averageBaseRentPerSquareMetre() == null
              ? ""
              : plain(f.averageBaseRentPerSquareMetre(), 2),
          "€/m²"
        });
    rows.add(new String[] {"Kaltmiete Hochrechnung", plain(f.baseRentProjection()), "€/Jahr"});
    rows.add(new String[] {"Kaltmiete Soll im Jahr", plain(f.yearlyBaseRentDue()), "€/Jahr"});

    StringBuilder out = new StringBuilder();
    for (String[] row : rows) {
      for (int i = 0; i < row.length; i++) {
        if (i > 0) {
          out.append(';');
        }
        out.append(csvField(row[i]));
      }
      out.append("\r\n");
    }
    return out.toString();
  }

  /**
   * Neutralises user-entered text (e.g. a property name) that Excel would run as a formula: a
   * leading {@code = + - @}, tab or line break gets a {@code '} in front (CSV injection). Only for
   * text cells; numbers may start with {@code -}.
   */
  static String csvText(String value) {
    if (!value.isEmpty() && "=+-@\t\r\n".indexOf(value.charAt(0)) >= 0) {
      return "'" + value;
    }
    return value;
  }

  /** Quotes a field if it contains the separator, a quote or a line break (RFC 4180). */
  static String csvField(String value) {
    if (value.contains(";")
        || value.contains("\"")
        || value.contains("\n")
        || value.contains("\r")) {
      return "\"" + value.replace("\"", "\"\"") + "\"";
    }
    return value;
  }

  /** An area without trailing zeros, e.g. "58" or "1.234,5". */
  static String area(BigDecimal value) {
    return decimal(value, "#,##0.##");
  }

  private static String percent(BigDecimal rate) {
    return decimal(rate.multiply(BigDecimal.valueOf(100)), "#,##0.0") + " %";
  }

  private static String decimal(BigDecimal value, String pattern) {
    DecimalFormat format = new DecimalFormat(pattern, GERMAN);
    format.setRoundingMode(RoundingMode.HALF_UP);
    return format.format(value);
  }

  static String plain(Money amount) {
    return plain(amount.amount(), Money.SCALE);
  }

  private static String plain(BigDecimal value, int scale) {
    return value.setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
  }

  private static String plainPercent(BigDecimal rate) {
    return plain(rate.multiply(BigDecimal.valueOf(100)), 1);
  }
}

package de.immomaster.masterdata;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The editable fields of a rental unit (F-02). The constraints carry German field messages (BR-11),
 * so the form and the CSV import (F-83) check the same rules with a {@code Validator}.
 *
 * <p>Texts are stripped and blank ones become {@code null}. Garages, parking spaces and storage
 * rooms are units of their own (E-15). There is no merged unit; a lease has several units instead
 * (E-16).
 *
 * @param code business key (Kürzel), unique per property ignoring case (BR-01). No "|", ";" or ":",
 *     which separate units in the CSV files (spec 5.1)
 * @param unitType type of the unit
 * @param location where it is in the building, e.g. "EG links", optional
 * @param livingArea living area in m², greater than 0; required for apartments, optional otherwise
 *     (BR-01)
 * @param meterNumbers meter numbers as free text, optional
 * @param rentableFrom first rentable day, {@code null} = no restriction
 * @param rentableUntil last rentable day (inclusive), {@code null} = no restriction; not before
 *     {@code rentableFrom}
 */
@CrossFieldRules
public record RentalUnitData(
    @NotNull(message = "Bitte ein Kürzel angeben.")
        @Size(max = 30, message = "Das Kürzel darf höchstens 30 Zeichen lang sein.")
        @Pattern(
            regexp = "[^|;:]*",
            message = "Das Kürzel darf kein „|“, kein „;“ und kein „:“ enthalten.")
        String code,
    @NotNull(message = "Bitte einen Typ auswählen.") UnitType unitType,
    @Size(max = 200, message = "Die Lage darf höchstens 200 Zeichen lang sein.") String location,
    @Positive(message = "Die Wohnfläche muss größer als 0 sein.")
        @Digits(
            integer = 8,
            fraction = 2,
            message = "Die Wohnfläche darf höchstens 8 Vor- und 2 Nachkommastellen haben.")
        BigDecimal livingArea,
    @Size(max = 500, message = "Die Zählernummern dürfen höchstens 500 Zeichen lang sein.")
        String meterNumbers,
    LocalDate rentableFrom,
    LocalDate rentableUntil) {

  /** Cleans the texts. */
  public RentalUnitData {
    code = clean(code);
    location = clean(location);
    meterNumbers = clean(meterNumbers);
  }

  private static String clean(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}

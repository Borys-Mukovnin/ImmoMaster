package de.immomaster.masterdata;

import de.immomaster.common.iban.Iban;
import de.immomaster.common.iban.ValidIban;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Locale;

/**
 * The editable fields of a property (F-01). The constraints carry German field messages (BR-11), so
 * the form and the CSV import (F-83) check the same rules with a {@code Validator}.
 *
 * <p>Texts are stripped and blank ones become {@code null}. The total living area is not a field,
 * it is derived from the units ({@link PropertyService#totalLivingArea(long)}).
 *
 * @param code unique business key (Liegenschaftskürzel), ignoring case
 * @param name display name (Bezeichnung)
 * @param street street without house number
 * @param houseNumber house number
 * @param postalCode postal code
 * @param city city
 * @param landlord landlord or owner, optional
 * @param sender sender line for letters, optional
 * @param signatory who signs letters, optional
 * @param bankAccountIban IBAN of the rent account, optional, valid check digits (BR-06)
 * @param bankAccountBic BIC of the rent account, optional
 * @param bankName name of the bank, optional
 * @param heatingType kind of heating, optional
 * @param fuelType fuel, optional
 * @param heatingConsumptionShare consumption share of the heating costs in percent, 50–70 (BR-07);
 *     {@code null} means the default 70 (E-06)
 * @param baseCostAllocationKey key for the base heating costs; {@code null} means the default AGT
 *     (E-06)
 */
public record PropertyData(
    @NotNull(message = "Bitte ein Kürzel angeben.")
        @Size(max = 30, message = "Das Kürzel darf höchstens 30 Zeichen lang sein.")
        String code,
    @NotNull(message = "Bitte eine Bezeichnung angeben.")
        @Size(max = 200, message = "Die Bezeichnung darf höchstens 200 Zeichen lang sein.")
        String name,
    @NotNull(message = "Bitte die Straße angeben.")
        @Size(max = 200, message = "Die Straße darf höchstens 200 Zeichen lang sein.")
        String street,
    @NotNull(message = "Bitte die Hausnummer angeben.")
        @Size(max = 20, message = "Die Hausnummer darf höchstens 20 Zeichen lang sein.")
        String houseNumber,
    @NotNull(message = "Bitte die Postleitzahl angeben.")
        @Size(max = 10, message = "Die Postleitzahl darf höchstens 10 Zeichen lang sein.")
        String postalCode,
    @NotNull(message = "Bitte den Ort angeben.")
        @Size(max = 100, message = "Der Ort darf höchstens 100 Zeichen lang sein.")
        String city,
    @Size(max = 300, message = "Der Vermieter darf höchstens 300 Zeichen lang sein.")
        String landlord,
    @Size(max = 500, message = "Der Absender darf höchstens 500 Zeichen lang sein.") String sender,
    @Size(max = 200, message = "Der Unterzeichner darf höchstens 200 Zeichen lang sein.")
        String signatory,
    @ValidIban String bankAccountIban,
    @Pattern(
            regexp = "[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?",
            message = "Bitte eine gültige BIC mit 8 oder 11 Zeichen angeben.")
        String bankAccountBic,
    @Size(max = 200, message = "Der Name der Bank darf höchstens 200 Zeichen lang sein.")
        String bankName,
    @Size(max = 100, message = "Die Heizungsart darf höchstens 100 Zeichen lang sein.")
        String heatingType,
    @Size(max = 100, message = "Der Brennstoff darf höchstens 100 Zeichen lang sein.")
        String fuelType,
    @DecimalMin(value = "50", message = SHARE_MESSAGE)
        @DecimalMax(value = "70", message = SHARE_MESSAGE)
        @Digits(
            integer = 10,
            fraction = 2,
            message = "Der Verbrauchsanteil darf höchstens 2 Nachkommastellen haben.")
        BigDecimal heatingConsumptionShare,
    BaseCostAllocationKey baseCostAllocationKey) {

  /** Default consumption share of the heating costs in percent (E-06). */
  public static final BigDecimal DEFAULT_CONSUMPTION_SHARE = BigDecimal.valueOf(70);

  private static final String SHARE_MESSAGE =
      "Der Verbrauchsanteil der Heizkosten muss zwischen 50 und 70 % liegen.";

  /** Cleans the texts and fills in the defaults of E-06. */
  public PropertyData {
    code = clean(code);
    name = clean(name);
    street = clean(street);
    houseNumber = clean(houseNumber);
    postalCode = clean(postalCode);
    city = clean(city);
    landlord = clean(landlord);
    sender = clean(sender);
    signatory = clean(signatory);
    // An invalid IBAN stays as typed, so the form can show it again.
    bankAccountIban =
        Iban.isValid(bankAccountIban) ? Iban.normalize(bankAccountIban) : clean(bankAccountIban);
    bankAccountBic = clean(bankAccountBic);
    if (bankAccountBic != null) {
      bankAccountBic = bankAccountBic.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }
    bankName = clean(bankName);
    heatingType = clean(heatingType);
    fuelType = clean(fuelType);
    if (heatingConsumptionShare == null) {
      heatingConsumptionShare = DEFAULT_CONSUMPTION_SHARE;
    }
    if (baseCostAllocationKey == null) {
      baseCostAllocationKey = BaseCostAllocationKey.AGT;
    }
  }

  /** The same data with the IBAN masked, for users who must not see it (3.3.1). */
  public PropertyData withMaskedIban() {
    return new PropertyData(
        code,
        name,
        street,
        houseNumber,
        postalCode,
        city,
        landlord,
        sender,
        signatory,
        Iban.mask(bankAccountIban),
        bankAccountBic,
        bankName,
        heatingType,
        fuelType,
        heatingConsumptionShare,
        baseCostAllocationKey);
  }

  private static String clean(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}

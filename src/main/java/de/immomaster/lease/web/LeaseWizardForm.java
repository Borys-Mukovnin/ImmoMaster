package de.immomaster.lease.web;

import de.immomaster.common.Money;
import de.immomaster.lease.ConditionData;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeaseDraft;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitData;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.RentComponentType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.validation.BindingResult;

/**
 * All fields of the wizard „Mietvertrag anlegen“ (F-10, UC-04, figure 9). The whole form is posted
 * on every step, the fields of the other steps as hidden inputs, so the wizard keeps no state on
 * the server. Everything the user types is bound as text: wrong input gets a German field message
 * and stays in the field (BR-11).
 */
public class LeaseWizardForm {

  static final int LAST_STEP = 4;
  static final int DEFAULT_NOTICE_PERIOD_MONTHS = 3;

  private static final DateTimeFormatter GERMAN_DATE =
      DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);

  /** 1234, 1.234 or 1234.5 with an optional decimal comma, e.g. 1.234,56. */
  private static final Pattern GERMAN_THOUSANDS = Pattern.compile("\\d{1,3}(\\.\\d{3})+(,\\d*)?");

  private static final Pattern DECIMAL = Pattern.compile("-?\\d+([.,]\\d+)?");
  private static final Pattern DIGITS = Pattern.compile("\\d{1,9}");
  private static final int MIN_YEAR = 1900;
  private static final int MAX_YEAR = 2099;

  private int step = 1;
  private Long draftId;
  private Long version;
  private String leaseNumber;
  private String propertyId;
  private boolean propertyPreset;
  private String leaseType;
  private String startDate;
  private String endDate;
  private boolean openEnded = true;
  private String noticePeriodMonths = String.valueOf(DEFAULT_NOTICE_PERIOD_MONTHS);
  private String remark;
  private List<UnitRow> units = new ArrayList<>(List.of(new UnitRow()));
  private List<PartyRow> parties = new ArrayList<>();
  private String personQuery;
  private String baseRent;
  private String prepaymentOperating;
  private String prepaymentHeating;
  private String prepaymentUtilities;
  private String householdSize;

  /** One rental unit of the lease (Vertragsposition). */
  public static class UnitRow {
    private String rentalUnitId;
    private String share = "1";
    private String additionalRent;

    public UnitRow() {}

    UnitRow(String rentalUnitId, String share, String additionalRent) {
      this.rentalUnitId = rentalUnitId;
      this.share = share;
      this.additionalRent = additionalRent;
    }

    public String getRentalUnitId() {
      return rentalUnitId;
    }

    public void setRentalUnitId(String rentalUnitId) {
      this.rentalUnitId = rentalUnitId;
    }

    public String getShare() {
      return share;
    }

    public void setShare(String share) {
      this.share = share;
    }

    public String getAdditionalRent() {
      return additionalRent;
    }

    public void setAdditionalRent(String additionalRent) {
      this.additionalRent = additionalRent;
    }
  }

  /** One party of the lease. */
  public static class PartyRow {
    private String personId;
    private String role = PartyRole.MAIN_TENANT.name();

    public PartyRow() {}

    PartyRow(String personId, String role) {
      this.personId = personId;
      this.role = role;
    }

    public String getPersonId() {
      return personId;
    }

    public void setPersonId(String personId) {
      this.personId = personId;
    }

    public String getRole() {
      return role;
    }

    public void setRole(String role) {
      this.role = role;
    }
  }

  /** Fills the form from a stored draft. */
  static LeaseWizardForm of(LeaseDraft draft, Long propertyId) {
    LeaseWizardForm form = new LeaseWizardForm();
    LeaseData data = draft.data();
    form.draftId = draft.lease().id();
    form.version = draft.version();
    form.leaseNumber = draft.lease().leaseNumber();
    form.propertyId = propertyId == null ? null : propertyId.toString();
    form.propertyPreset = propertyId != null;
    form.leaseType = data.leaseType().name();
    form.startDate = data.startDate().toString();
    form.endDate = data.endDate() == null ? null : data.endDate().toString();
    form.openEnded = data.endDate() == null;
    form.noticePeriodMonths =
        data.noticePeriodMonths() == null ? null : data.noticePeriodMonths().toString();
    form.remark = data.remark();
    form.units = new ArrayList<>();
    for (LeaseUnitData unit : data.leaseUnits()) {
      form.units.add(
          new UnitRow(
              unit.rentalUnitId().toString(),
              unit.share() == null ? "1" : decimal(unit.share()),
              amount(unit.additionalRent())));
    }
    if (form.units.isEmpty()) {
      form.units.add(new UnitRow());
    }
    form.parties = new ArrayList<>();
    for (LeasePartyData party : data.parties()) {
      form.parties.add(new PartyRow(party.personId().toString(), party.role().name()));
    }
    ConditionData conditions = data.conditions();
    if (conditions != null) {
      form.baseRent = amount(conditions.baseRent());
      form.prepaymentOperating =
          amount(conditions.prepayments().get(RentComponentType.PREPAYMENT_OPERATING));
      form.prepaymentHeating =
          amount(conditions.prepayments().get(RentComponentType.PREPAYMENT_HEATING));
      form.prepaymentUtilities =
          amount(conditions.prepayments().get(RentComponentType.PREPAYMENT_UTILITIES));
      form.householdSize =
          conditions.householdSize() == null ? null : conditions.householdSize().toString();
    }
    return form;
  }

  private static String amount(Money money) {
    return money == null ? null : decimal(money.rounded().amount());
  }

  private static String decimal(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /**
   * Parses the fields of the steps up to {@code lastStep}; problems are added to {@code binding} as
   * German field errors.
   *
   * @param binding receives the field errors
   * @param lastStep the fields of steps after this one are left out
   * @param required whether missing input is an error; a draft may be incomplete
   * @return the lease data; only usable if {@code binding} has no errors
   */
  LeaseData toData(BindingResult binding, int lastStep, boolean required) {
    if (required && parseId(propertyId, "propertyId", binding) == null) {
      reject(binding, "propertyId", "Bitte die Liegenschaft wählen.");
    }
    LeaseType type = parseLeaseType(binding, required);
    LocalDate start = parseDate(startDate, "startDate", binding);
    if (start == null && required && !binding.hasFieldErrors("startDate")) {
      reject(binding, "startDate", "Bitte den Mietbeginn angeben.");
    }
    if (openEnded && endDate != null && !endDate.isBlank()) {
      reject(
          binding,
          "endDate",
          "Bitte entweder ein Mietende angeben oder „unbefristeter Vertrag“ ankreuzen, nicht"
              + " beides.");
    }
    LocalDate end = openEnded ? null : parseDate(endDate, "endDate", binding);
    if (!openEnded && end == null && required && !binding.hasFieldErrors("endDate")) {
      reject(
          binding, "endDate", "Bitte das Mietende angeben oder „unbefristeter Vertrag“ ankreuzen.");
    }
    if (start != null && end != null && end.isBefore(start)) {
      reject(binding, "endDate", "Das Mietende darf nicht vor dem Mietbeginn liegen.");
    }
    Integer notice = parseCount(noticePeriodMonths, "noticePeriodMonths", binding);
    List<LeaseUnitData> leaseUnits = parseUnits(binding, required, lastStep >= 3);
    List<LeasePartyData> leaseParties = lastStep >= 2 ? parseParties(binding, required) : List.of();
    ConditionData conditions = lastStep >= 3 ? parseConditions(binding, required) : null;
    return new LeaseData(
        type, start, end, notice, leaseParties, leaseUnits, conditions, blankToNull(remark));
  }

  private LeaseType parseLeaseType(BindingResult binding, boolean required) {
    if (leaseType == null || leaseType.isBlank()) {
      if (required) {
        reject(binding, "leaseType", "Bitte die Vertragsart wählen.");
      }
      return null;
    }
    try {
      return LeaseType.valueOf(leaseType);
    } catch (IllegalArgumentException e) {
      reject(binding, "leaseType", "Bitte die Vertragsart wählen.");
      return null;
    }
  }

  private List<LeaseUnitData> parseUnits(
      BindingResult binding, boolean required, boolean withRents) {
    List<LeaseUnitData> result = new ArrayList<>();
    for (int i = 0; i < units.size(); i++) {
      UnitRow row = units.get(i);
      String prefix = "units[" + i + "].";
      Long unitId = parseId(row.rentalUnitId, prefix + "rentalUnitId", binding);
      if (unitId == null) {
        if (required && !binding.hasFieldErrors(prefix + "rentalUnitId")) {
          reject(binding, prefix + "rentalUnitId", "Bitte die Mieteinheit wählen.");
        }
        continue;
      }
      BigDecimal share = parseShare(row.share, prefix + "share", binding);
      Money additionalRent =
          withRents ? parseAmount(row.additionalRent, prefix + "additionalRent", binding) : null;
      result.add(new LeaseUnitData(unitId, share, additionalRent));
    }
    if (required && result.isEmpty() && units.isEmpty()) {
      reject(binding, "units", "Bitte mindestens eine Mieteinheit wählen.");
    }
    return result;
  }

  private List<LeasePartyData> parseParties(BindingResult binding, boolean required) {
    List<LeasePartyData> result = new ArrayList<>();
    for (int i = 0; i < parties.size(); i++) {
      PartyRow row = parties.get(i);
      Long personId = parseId(row.personId, "parties[" + i + "].personId", binding);
      PartyRole role;
      try {
        role = PartyRole.valueOf(row.role);
      } catch (IllegalArgumentException | NullPointerException e) {
        reject(binding, "parties[" + i + "].role", "Bitte die Rolle wählen.");
        continue;
      }
      if (personId != null) {
        result.add(new LeasePartyData(personId, role));
      }
    }
    if (required && result.isEmpty() && !binding.hasFieldErrors("parties*")) {
      reject(binding, "parties", "Bitte mindestens eine Vertragspartei hinzufügen.");
    }
    return result;
  }

  private ConditionData parseConditions(BindingResult binding, boolean required) {
    Money base = parseAmount(baseRent, "baseRent", binding);
    if (base == null && required && !binding.hasFieldErrors("baseRent")) {
      reject(binding, "baseRent", "Bitte die Kaltmiete angeben.");
    }
    Map<RentComponentType, Money> prepayments = new EnumMap<>(RentComponentType.class);
    putIfPresent(
        prepayments,
        RentComponentType.PREPAYMENT_OPERATING,
        parseAmount(prepaymentOperating, "prepaymentOperating", binding));
    putIfPresent(
        prepayments,
        RentComponentType.PREPAYMENT_HEATING,
        parseAmount(prepaymentHeating, "prepaymentHeating", binding));
    putIfPresent(
        prepayments,
        RentComponentType.PREPAYMENT_UTILITIES,
        parseAmount(prepaymentUtilities, "prepaymentUtilities", binding));
    Integer household = parseCount(householdSize, "householdSize", binding);
    if (household == null && required && !binding.hasFieldErrors("householdSize")) {
      reject(binding, "householdSize", "Bitte die Anzahl der Personen im Haushalt angeben.");
    }
    boolean anyAdditionalRent =
        units.stream().anyMatch(u -> u.additionalRent != null && !u.additionalRent.isBlank());
    if (!required && base == null && household == null && prepayments.isEmpty()) {
      return anyAdditionalRent ? new ConditionData(null, prepayments, null) : null;
    }
    return new ConditionData(base, prepayments, household);
  }

  private static void putIfPresent(
      Map<RentComponentType, Money> map, RentComponentType type, Money amount) {
    if (amount != null) {
      map.put(type, amount);
    }
  }

  private static Long parseId(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      return Long.valueOf(text.strip());
    } catch (NumberFormatException e) {
      reject(binding, field, "Bitte einen Eintrag aus der Liste wählen.");
      return null;
    }
  }

  private static LocalDate parseDate(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    String value = text.strip();
    LocalDate date;
    try {
      date = value.contains(".") ? LocalDate.parse(value, GERMAN_DATE) : LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      reject(binding, field, "Bitte ein gültiges Datum im Format TT.MM.JJJJ eingeben.");
      return null;
    }
    if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
      reject(binding, field, "Bitte ein gültiges Datum im Format TT.MM.JJJJ eingeben.");
      return null;
    }
    return date;
  }

  private static Integer parseCount(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    if (!DIGITS.matcher(text.strip()).matches()) {
      reject(binding, field, "Bitte eine ganze Zahl ab 0 eingeben.");
      return null;
    }
    return Integer.valueOf(text.strip());
  }

  private static BigDecimal parseShare(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    BigDecimal share = parseDecimal(text);
    if (share == null || share.signum() <= 0 || share.compareTo(BigDecimal.ONE) > 0) {
      reject(binding, field, "Bitte einen Anteil größer 0 und höchstens 1 eingeben, z. B. 0,5.");
      return null;
    }
    return share;
  }

  private static Money parseAmount(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    BigDecimal amount = parseDecimal(text.replace("€", ""));
    if (amount == null) {
      reject(binding, field, "Bitte einen Betrag wie 650,00 eingeben.");
      return null;
    }
    if (amount.signum() < 0) {
      reject(binding, field, "Der Betrag darf nicht negativ sein.");
      return null;
    }
    if (amount.stripTrailingZeros().scale() > Money.SCALE) {
      reject(binding, field, "Der Betrag darf höchstens zwei Nachkommastellen haben.");
      return null;
    }
    return Money.of(amount);
  }

  /** Accepts 0,5 and 0.5 as well as 1.234,56; returns {@code null} for anything else. */
  private static BigDecimal parseDecimal(String text) {
    String value = text.strip().replace(" ", "");
    if (GERMAN_THOUSANDS.matcher(value).matches()) {
      value = value.replace(".", "");
    }
    if (!DECIMAL.matcher(value).matches()) {
      return null;
    }
    return new BigDecimal(value.replace(',', '.'));
  }

  private static String blankToNull(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }

  private static void reject(BindingResult binding, String field, String message) {
    binding.rejectValue(field, "invalid", message);
  }

  /** The start date if it is valid, for the side panels; otherwise {@code null}. */
  LocalDate startDateOrNull() {
    return lenientDate(startDate);
  }

  private static LocalDate lenientDate(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    String value = text.strip();
    try {
      return value.contains(".") ? LocalDate.parse(value, GERMAN_DATE) : LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** The end date if the lease has one and it is valid; otherwise {@code null}. */
  LocalDate endDateOrNull() {
    return openEnded ? null : lenientDate(endDate);
  }

  /** The property ID if it is a number; otherwise {@code null}. */
  Long propertyIdOrNull() {
    try {
      return propertyId == null || propertyId.isBlank() ? null : Long.valueOf(propertyId.strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  public int getStep() {
    return step;
  }

  public void setStep(int step) {
    this.step = Math.max(1, Math.min(LAST_STEP, step));
  }

  public Long getDraftId() {
    return draftId;
  }

  public void setDraftId(Long draftId) {
    this.draftId = draftId;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  public String getLeaseNumber() {
    return leaseNumber;
  }

  public void setLeaseNumber(String leaseNumber) {
    // the hidden field sends "" before the first save
    this.leaseNumber = blankToNull(leaseNumber);
  }

  public String getPropertyId() {
    return propertyId;
  }

  public void setPropertyId(String propertyId) {
    this.propertyId = propertyId;
  }

  /** Whether the property was chosen before the wizard and is shown read-only (figure 9). */
  public boolean isPropertyPreset() {
    return propertyPreset;
  }

  public void setPropertyPreset(boolean propertyPreset) {
    this.propertyPreset = propertyPreset;
  }

  public String getLeaseType() {
    return leaseType;
  }

  public void setLeaseType(String leaseType) {
    this.leaseType = leaseType;
  }

  public String getStartDate() {
    return startDate;
  }

  public void setStartDate(String startDate) {
    this.startDate = startDate;
  }

  public String getEndDate() {
    return endDate;
  }

  public void setEndDate(String endDate) {
    this.endDate = endDate;
  }

  public boolean isOpenEnded() {
    return openEnded;
  }

  public void setOpenEnded(boolean openEnded) {
    this.openEnded = openEnded;
  }

  public String getNoticePeriodMonths() {
    return noticePeriodMonths;
  }

  public void setNoticePeriodMonths(String noticePeriodMonths) {
    this.noticePeriodMonths = noticePeriodMonths;
  }

  public String getRemark() {
    return remark;
  }

  public void setRemark(String remark) {
    this.remark = remark;
  }

  public List<UnitRow> getUnits() {
    return units;
  }

  public void setUnits(List<UnitRow> units) {
    this.units = units == null ? new ArrayList<>() : units;
  }

  public List<PartyRow> getParties() {
    return parties;
  }

  public void setParties(List<PartyRow> parties) {
    this.parties = parties == null ? new ArrayList<>() : parties;
  }

  public String getPersonQuery() {
    return personQuery;
  }

  public void setPersonQuery(String personQuery) {
    this.personQuery = personQuery;
  }

  public String getBaseRent() {
    return baseRent;
  }

  public void setBaseRent(String baseRent) {
    this.baseRent = baseRent;
  }

  public String getPrepaymentOperating() {
    return prepaymentOperating;
  }

  public void setPrepaymentOperating(String prepaymentOperating) {
    this.prepaymentOperating = prepaymentOperating;
  }

  public String getPrepaymentHeating() {
    return prepaymentHeating;
  }

  public void setPrepaymentHeating(String prepaymentHeating) {
    this.prepaymentHeating = prepaymentHeating;
  }

  public String getPrepaymentUtilities() {
    return prepaymentUtilities;
  }

  public void setPrepaymentUtilities(String prepaymentUtilities) {
    this.prepaymentUtilities = prepaymentUtilities;
  }

  public String getHouseholdSize() {
    return householdSize;
  }

  public void setHouseholdSize(String householdSize) {
    this.householdSize = householdSize;
  }
}

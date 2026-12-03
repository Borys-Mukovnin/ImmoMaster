package de.immomaster.lease.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.RentComponentType;
import de.immomaster.lease.web.LeaseWizardForm.PartyRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;

/** BR-11: the wizard form parses German input and gives German field messages. */
class LeaseWizardFormTest {

  private static LeaseWizardForm complete() {
    LeaseWizardForm form = new LeaseWizardForm();
    form.setPropertyId("8701");
    form.setLeaseType("RESIDENTIAL");
    form.setStartDate("2025-12-01");
    form.getUnits().getFirst().setRentalUnitId("8711");
    form.getUnits().getFirst().setAdditionalRent("25");
    form.setParties(List.of(new PartyRow("8721", "MAIN_TENANT")));
    form.setBaseRent("1.234,56");
    form.setPrepaymentOperating("120,5");
    form.setHouseholdSize("2");
    return form;
  }

  private static String message(BindingResult binding, String field) {
    return binding.getFieldError(field) == null
        ? null
        : binding.getFieldError(field).getDefaultMessage();
  }

  @Test
  @DisplayName("BR-11: German amounts, ISO and German dates, open end and default share")
  void parsesCompleteForm() {
    LeaseWizardForm form = complete();
    form.setStartDate("01.12.2025");
    BindingResult binding = new BeanPropertyBindingResult(form, "form");

    LeaseData data = form.toData(binding, 4, true);

    assertThat(binding.hasErrors()).isFalse();
    assertThat(data.leaseType()).isEqualTo(LeaseType.RESIDENTIAL);
    assertThat(data.startDate()).isEqualTo(LocalDate.of(2025, 12, 1));
    assertThat(data.endDate()).isNull();
    assertThat(data.noticePeriodMonths()).isEqualTo(3);
    assertThat(data.leaseUnits().getFirst().share()).isEqualByComparingTo(BigDecimal.ONE);
    assertThat(data.leaseUnits().getFirst().additionalRent()).isEqualTo(Money.of("25"));
    assertThat(data.parties().getFirst().role()).isEqualTo(PartyRole.MAIN_TENANT);
    assertThat(data.conditions().baseRent()).isEqualTo(Money.of("1234.56"));
    assertThat(data.conditions().prepayments())
        .containsEntry(RentComponentType.PREPAYMENT_OPERATING, Money.of("120.5"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "abc      | Bitte einen Betrag wie 650,00 eingeben.",
        "-5       | Der Betrag darf nicht negativ sein.",
        "10,001   | Der Betrag darf höchstens zwei Nachkommastellen haben.",
        "1,234.56 | Bitte einen Betrag wie 650,00 eingeben."
      })
  @DisplayName("BR-11: wrong amounts get a German field message")
  void wrongAmounts(String input, String expected) {
    LeaseWizardForm form = complete();
    form.setBaseRent(input);
    BindingResult binding = new BeanPropertyBindingResult(form, "form");

    form.toData(binding, 4, true);

    assertThat(message(binding, "baseRent")).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"0", "1,5", "-0,5", "halb"})
  @DisplayName("F-10: the share must be > 0 and <= 1")
  void wrongShares(String share) {
    LeaseWizardForm form = complete();
    form.getUnits().getFirst().setShare(share);
    BindingResult binding = new BeanPropertyBindingResult(form, "form");

    form.toData(binding, 1, true);

    assertThat(message(binding, "units[0].share"))
        .isEqualTo("Bitte einen Anteil größer 0 und höchstens 1 eingeben, z. B. 0,5.");
  }

  @Test
  @DisplayName("BR-11: end before start, missing end without open end, impossible date")
  void wrongDates() {
    LeaseWizardForm form = complete();
    form.setOpenEnded(false);
    BindingResult missing = new BeanPropertyBindingResult(form, "form");
    form.toData(missing, 1, true);
    assertThat(message(missing, "endDate")).contains("„unbefristeter Vertrag“");

    form.setEndDate("2025-11-30");
    BindingResult before = new BeanPropertyBindingResult(form, "form");
    form.toData(before, 1, true);
    assertThat(message(before, "endDate"))
        .isEqualTo("Das Mietende darf nicht vor dem Mietbeginn liegen.");

    form.setStartDate("31.02.2025");
    BindingResult impossible = new BeanPropertyBindingResult(form, "form");
    form.toData(impossible, 1, true);
    assertThat(message(impossible, "startDate"))
        .isEqualTo("Bitte ein gültiges Datum im Format TT.MM.JJJJ eingeben.");
  }

  @Test
  @DisplayName("BR-11: an end date with „unbefristeter Vertrag“ ticked is not dropped silently")
  void endDateWhileOpenEnded() {
    LeaseWizardForm form = complete();
    form.setEndDate("2026-11-30");
    BindingResult binding = new BeanPropertyBindingResult(form, "form");

    form.toData(binding, 1, true);

    assertThat(message(binding, "endDate")).contains("nicht beides");
  }

  @Test
  @DisplayName("3.5: German dates also reach the side panels")
  void germanDatesForPanels() {
    LeaseWizardForm form = complete();
    form.setStartDate("01.12.2025");
    form.setOpenEnded(false);
    form.setEndDate("30.11.2026");

    assertThat(form.startDateOrNull()).isEqualTo(LocalDate.of(2025, 12, 1));
    assertThat(form.endDateOrNull()).isEqualTo(LocalDate.of(2026, 11, 30));
  }

  @Test
  @DisplayName("F-10: a draft may be incomplete; later steps are left out")
  void draftMayBeIncomplete() {
    LeaseWizardForm form = new LeaseWizardForm();
    form.setLeaseType("GARAGE_PARKING");
    form.setStartDate("2025-03-01");
    BindingResult binding = new BeanPropertyBindingResult(form, "form");

    LeaseData data = form.toData(binding, 4, false);

    assertThat(binding.hasErrors()).isFalse();
    assertThat(data.leaseUnits()).isEmpty();
    assertThat(data.parties()).isEmpty();
    assertThat(data.conditions()).isNull();
  }
}

package de.immomaster.lease.web;

import de.immomaster.lease.TerminatingParty;
import de.immomaster.lease.TerminationData;
import java.time.LocalDate;
import org.springframework.validation.BindingResult;

/** Form „Kündigung erfassen“ (F-13, UC-06). Dates as the browser sends them (2027-04-05). */
public class TerminationForm {

  private static final String INVALID_DATE = "Bitte ein gültiges Datum angeben.";

  private long version;
  private String receivedOn;
  private String terminatedBy;
  private String endDate;

  /** The form of a lease: its recorded termination, or empty. */
  static TerminationForm of(long version, TerminationData termination) {
    TerminationForm form = new TerminationForm();
    form.version = version;
    if (termination != null) {
      form.receivedOn = termination.receivedOn().toString();
      form.terminatedBy = termination.terminatedBy().name();
      form.endDate = termination.endDate().toString();
    }
    return form;
  }

  /** The day of receipt; {@code null} if empty or invalid (then with a field error). */
  LocalDate receivedOnDate(BindingResult binding) {
    return date("receivedOn", receivedOn, true, binding);
  }

  /** Who terminated; {@code null} if not chosen (then with a field error). */
  TerminatingParty party(BindingResult binding) {
    if (terminatedBy != null) {
      for (TerminatingParty party : TerminatingParty.values()) {
        if (party.name().equals(terminatedBy)) {
          return party;
        }
      }
    }
    binding.rejectValue("terminatedBy", "required", "Bitte angeben, wer gekündigt hat.");
    return null;
  }

  /** The end date; {@code null} if empty (take the proposal) or invalid (with a field error). */
  LocalDate endDateValue(BindingResult binding) {
    return date("endDate", endDate, false, binding);
  }

  private static LocalDate date(
      String field, String text, boolean required, BindingResult binding) {
    if (text == null || text.isBlank()) {
      if (required) {
        binding.rejectValue(field, "required", "Bitte das Datum angeben.");
      }
      return null;
    }
    LocalDate date = ConditionChangeForm.date(text);
    if (date == null) {
      binding.rejectValue(field, "invalid", INVALID_DATE);
    }
    return date;
  }

  public long getVersion() {
    return version;
  }

  public void setVersion(long version) {
    this.version = version;
  }

  public String getReceivedOn() {
    return receivedOn;
  }

  public void setReceivedOn(String receivedOn) {
    this.receivedOn = receivedOn;
  }

  public String getTerminatedBy() {
    return terminatedBy;
  }

  public void setTerminatedBy(String terminatedBy) {
    this.terminatedBy = terminatedBy;
  }

  public String getEndDate() {
    return endDate;
  }

  public void setEndDate(String endDate) {
    this.endDate = endDate;
  }
}

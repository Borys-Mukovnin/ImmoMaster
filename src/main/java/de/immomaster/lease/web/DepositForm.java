package de.immomaster.lease.web;

import de.immomaster.common.Money;
import de.immomaster.lease.DepositData;
import de.immomaster.lease.DepositDetails;
import de.immomaster.lease.DepositPaymentData;
import de.immomaster.lease.DepositType;
import de.immomaster.lease.web.ConditionChangeForm.Amounts;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.validation.BindingResult;

/**
 * Form "Kaution" (F-14). Amounts are text in German notation; dates are ISO text from date inputs.
 * Payment rows left completely empty are ignored, so the form can offer free rows without script.
 */
public class DepositForm {

  /** Free payment rows offered below the recorded ones. */
  static final int FREE_ROWS = 3;

  private long version;
  private String depositType;
  private String amount;
  private List<PaymentRow> payments = new ArrayList<>();
  private String refundDate;
  private String refundAmount;
  private String offsetNote;
  private String excessReason;

  /** An empty form with free payment rows. */
  static DepositForm empty(long version) {
    DepositForm form = new DepositForm();
    form.version = version;
    form.addFreeRows();
    return form;
  }

  /** The form prefilled with the stored deposit. */
  static DepositForm of(DepositDetails deposit, long version) {
    DepositForm form = new DepositForm();
    form.version = version;
    form.depositType = deposit.depositType().name();
    form.amount = Amounts.input(deposit.amount());
    deposit
        .payments()
        .forEach(p ->
            form.payments.add(
                new PaymentRow(p.receivedOn().toString(), Amounts.input(p.amount()))));
    form.refundDate = deposit.refundDate() == null ? "" : deposit.refundDate().toString();
    form.refundAmount = Amounts.input(deposit.refundAmount());
    form.offsetNote = deposit.offsetNote();
    form.excessReason = deposit.excessReason();
    form.addFreeRows();
    return form;
  }

  /** Adds empty rows so that {@link #FREE_ROWS} are free (after a failed save, too). */
  void addFreeRows() {
    long free = payments.stream().filter(PaymentRow::isEmpty).count();
    for (long i = free; i < FREE_ROWS; i++) {
      payments.add(new PaymentRow("", ""));
    }
  }

  /**
   * Parses the form. Unreadable values become field errors in {@code binding}; then the result is
   * {@code null}. The service checks the rest.
   */
  DepositData toData(BindingResult binding) {
    DepositType type = null;
    try {
      type = depositType == null || depositType.isBlank() ? null : DepositType.valueOf(depositType);
    } catch (IllegalArgumentException e) {
      // unknown value: same message as none
    }
    if (type == null) {
      binding.rejectValue("depositType", "required", "Bitte die Kautionsart wählen.");
    }
    Money total = Amounts.parse(amount, "amount", binding);
    if (total == null && !binding.hasFieldErrors("amount")) {
      binding.rejectValue("amount", "required", "Bitte den Kautionsbetrag angeben.");
    }
    List<DepositPaymentData> received = new ArrayList<>();
    for (int i = 0; i < payments.size(); i++) {
      PaymentRow row = payments.get(i);
      if (row == null || row.isEmpty()) {
        continue;
      }
      String prefix = "payments[" + i + "].";
      LocalDate day = date(row.receivedOn, prefix + "receivedOn", binding);
      Money paid = Amounts.parse(row.amount, prefix + "amount", binding);
      if (day == null && !binding.hasFieldErrors(prefix + "receivedOn")) {
        binding.rejectValue(prefix + "receivedOn", "required", "Bitte das Datum angeben.");
      }
      if (paid == null && !binding.hasFieldErrors(prefix + "amount")) {
        binding.rejectValue(prefix + "amount", "required", "Bitte den Betrag angeben.");
      }
      received.add(new DepositPaymentData(day, paid));
    }
    LocalDate refundDay = date(refundDate, "refundDate", binding);
    Money refund = Amounts.parse(refundAmount, "refundAmount", binding);
    if (binding.hasErrors()) {
      return null;
    }
    return new DepositData(type, total, received, refundDay, refund, offsetNote, excessReason);
  }

  private static LocalDate date(String text, String field, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    LocalDate day = ConditionChangeForm.date(text);
    if (day == null) {
      binding.rejectValue(field, "date", "Bitte ein gültiges Datum eingeben.");
    }
    return day;
  }

  public long getVersion() {
    return version;
  }

  public void setVersion(long version) {
    this.version = version;
  }

  public String getDepositType() {
    return depositType;
  }

  public void setDepositType(String depositType) {
    this.depositType = depositType;
  }

  public String getAmount() {
    return amount;
  }

  public void setAmount(String amount) {
    this.amount = amount;
  }

  public List<PaymentRow> getPayments() {
    return payments;
  }

  public void setPayments(List<PaymentRow> payments) {
    this.payments = payments;
  }

  public String getRefundDate() {
    return refundDate;
  }

  public void setRefundDate(String refundDate) {
    this.refundDate = refundDate;
  }

  public String getRefundAmount() {
    return refundAmount;
  }

  public void setRefundAmount(String refundAmount) {
    this.refundAmount = refundAmount;
  }

  public String getOffsetNote() {
    return offsetNote;
  }

  public void setOffsetNote(String offsetNote) {
    this.offsetNote = offsetNote;
  }

  public String getExcessReason() {
    return excessReason;
  }

  public void setExcessReason(String excessReason) {
    this.excessReason = excessReason;
  }

  /** One payment row of the form. */
  public static class PaymentRow {

    private String receivedOn;
    private String amount;

    public PaymentRow() {}

    PaymentRow(String receivedOn, String amount) {
      this.receivedOn = receivedOn;
      this.amount = amount;
    }

    boolean isEmpty() {
      return (receivedOn == null || receivedOn.isBlank()) && (amount == null || amount.isBlank());
    }

    public String getReceivedOn() {
      return receivedOn;
    }

    public void setReceivedOn(String receivedOn) {
      this.receivedOn = receivedOn;
    }

    public String getAmount() {
      return amount;
    }

    public void setAmount(String amount) {
      this.amount = amount;
    }
  }
}

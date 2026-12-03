package de.immomaster.masterdata.web;

import de.immomaster.masterdata.UnitBlockData;
import de.immomaster.masterdata.UnitBlockDetails;
import jakarta.validation.Validator;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

/**
 * Form of one block of a rental unit (F-02). A unit page has one such form per block and one for a
 * new block, so the messages are kept per form in {@link #getErrors()} (BR-11).
 */
public class UnitBlockForm {

  private static final String DATE_EXAMPLE = "01.04.2026";

  private Long id;
  private Long version;
  private String validFrom;
  private String validTo;
  private String reason;
  private final Map<String, String> errors = new LinkedHashMap<>();

  /** The form of a stored block. */
  static UnitBlockForm of(UnitBlockDetails block) {
    UnitBlockForm form = new UnitBlockForm();
    form.id = block.id();
    form.version = block.version();
    form.validFrom = FormValues.text(block.data().validFrom());
    form.validTo = FormValues.text(block.data().validTo());
    form.reason = block.data().reason();
    return form;
  }

  /**
   * Parses and validates the fields with the constraints of {@link UnitBlockData}; the messages are
   * kept in {@link #getErrors()}.
   *
   * @return the data; only usable if there are no errors
   */
  UnitBlockData toData(Validator validator) {
    BindingResult binding = new BeanPropertyBindingResult(this, "block");
    UnitBlockData data =
        new UnitBlockData(
            FormValues.date("validFrom", validFrom, DATE_EXAMPLE, binding),
            FormValues.date("validTo", validTo, DATE_EXAMPLE, binding),
            reason);
    FormValues.validate(data, validator, binding);
    for (FieldError error : binding.getFieldErrors()) {
      errors.merge(error.getField(), error.getDefaultMessage(), (a, b) -> a + " " + b);
    }
    return data;
  }

  /** Field messages by field name; empty if the input is valid. */
  public Map<String, String> getErrors() {
    return errors;
  }

  public boolean hasErrors() {
    return !errors.isEmpty();
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  public String getValidFrom() {
    return validFrom;
  }

  public void setValidFrom(String validFrom) {
    this.validFrom = validFrom;
  }

  public String getValidTo() {
    return validTo;
  }

  public void setValidTo(String validTo) {
    this.validTo = validTo;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }
}

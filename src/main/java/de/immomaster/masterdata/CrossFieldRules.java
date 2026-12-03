package de.immomaster.masterdata;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;

/**
 * Rules of {@link RentalUnitData} and {@link UnitBlockData} that need more than one field. Each
 * violation is reported at the field to correct, so forms and the CSV import can show it there
 * (BR-11).
 */
@Constraint(
    validatedBy = {CrossFieldRules.UnitValidator.class, CrossFieldRules.BlockValidator.class})
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@interface CrossFieldRules {

  /** Not shown; every rule has its own message. */
  String message() default "";

  /** Validation groups. */
  Class<?>[] groups() default {};

  /** Payload. */
  Class<? extends Payload>[] payload() default {};

  /** BR-01: apartments need a living area. F-02: "vermietbar bis" is not before "vermietbar ab". */
  class UnitValidator implements ConstraintValidator<CrossFieldRules, RentalUnitData> {

    @Override
    public boolean isValid(RentalUnitData data, ConstraintValidatorContext context) {
      context.disableDefaultConstraintViolation();
      boolean valid = true;
      if (data.unitType() == UnitType.APARTMENT && data.livingArea() == null) {
        valid = Checks.reject(context, "livingArea", "Bei Wohnungen ist die Wohnfläche Pflicht.");
      }
      if (Checks.endsBeforeStart(data.rentableFrom(), data.rentableUntil())) {
        valid =
            Checks.reject(
                context,
                "rentableUntil",
                "„Vermietbar bis“ darf nicht vor „vermietbar ab“ liegen.");
      }
      return valid;
    }
  }

  /** F-02: a block does not end before it starts. */
  class BlockValidator implements ConstraintValidator<CrossFieldRules, UnitBlockData> {

    @Override
    public boolean isValid(UnitBlockData data, ConstraintValidatorContext context) {
      context.disableDefaultConstraintViolation();
      return !Checks.endsBeforeStart(data.validFrom(), data.validTo())
          || Checks.reject(
              context, "validTo", "Das Ende der Sperre darf nicht vor dem Beginn liegen.");
    }
  }

  /** Shared by the validators; an annotation can't have methods of its own. */
  final class Checks {

    private Checks() {}

    private static boolean endsBeforeStart(LocalDate start, LocalDate end) {
      return start != null && end != null && end.isBefore(start);
    }

    /** Adds the violation and returns {@code false}, the result of the failed check. */
    private static boolean reject(
        ConstraintValidatorContext context, String field, String message) {
      context
          .buildConstraintViolationWithTemplate(message)
          .addPropertyNode(field)
          .addConstraintViolation();
      return false;
    }
  }
}

package de.immomaster.masterdata;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * The editable fields of a block of a rental unit (Sperrvermerk, F-02), with German field messages
 * (BR-11).
 *
 * @param validFrom first blocked day
 * @param validTo last blocked day (inclusive), {@code null} = open end; not before {@code
 *     validFrom}
 * @param reason why the unit is blocked, e.g. "Renovierung"; stripped, blank becomes {@code null}
 */
@CrossFieldRules
public record UnitBlockData(
    @NotNull(message = "Bitte den Beginn der Sperre angeben.") LocalDate validFrom,
    LocalDate validTo,
    @NotNull(message = "Bitte einen Grund für die Sperre angeben.")
        @Size(max = 500, message = "Der Grund darf höchstens 500 Zeichen lang sein.")
        String reason) {

  /** Cleans the reason. */
  public UnitBlockData {
    reason = reason == null || reason.isBlank() ? null : reason.strip();
  }
}

package de.immomaster.lease;

import java.time.LocalDate;
import java.util.List;

/**
 * The fields of a new lease (F-10, UC-04) as entered in the wizard. Validation happens in {@link
 * LeaseWriteService}, so a form can pass its values unchanged; a draft may leave fields empty.
 *
 * @param leaseType residential or garage/parking
 * @param startDate first day of the lease
 * @param endDate last day; {@code null} = open-ended
 * @param noticePeriodMonths notice period of the tenant in months; {@code null} = 3 (§ 573c BGB)
 * @param parties the parties, jointly liable; they are parties from the start date
 * @param leaseUnits the rental units with their shares; they are held for the whole lease term
 * @param conditions the first condition period; may be {@code null} for a draft
 */
public record LeaseData(
    LeaseType leaseType,
    LocalDate startDate,
    LocalDate endDate,
    Integer noticePeriodMonths,
    List<LeasePartyData> parties,
    List<LeaseUnitData> leaseUnits,
    ConditionData conditions) {

  public LeaseData {
    parties = parties == null ? List.of() : List.copyOf(parties);
    leaseUnits = leaseUnits == null ? List.of() : List.copyOf(leaseUnits);
  }
}

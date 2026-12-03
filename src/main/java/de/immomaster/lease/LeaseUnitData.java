package de.immomaster.lease;

import de.immomaster.common.Money;
import java.math.BigDecimal;

/**
 * A rental unit of a new lease (Vertragsposition, F-10).
 *
 * @param rentalUnitId the rental unit (masterdata)
 * @param share the share, 0 &lt; share ≤ 1; {@code null} = 1 (e.g. 0.5 for half a garage)
 * @param additionalRent monthly additional rent for this unit (e.g. for a garage), {@code null} =
 *     none
 */
public record LeaseUnitData(Long rentalUnitId, BigDecimal share, Money additionalRent) {}

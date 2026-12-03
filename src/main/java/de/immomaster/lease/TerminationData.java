package de.immomaster.lease;

import java.time.LocalDate;

/**
 * A termination of a lease (Kündigung, F-13).
 *
 * @param receivedOn the day the termination was received (Kündigungszugang)
 * @param terminatedBy who terminated
 * @param endDate the last day of the lease: the proposal of {@link
 *     TerminationService#proposeEndDate} or a date the user chose
 */
public record TerminationData(
    LocalDate receivedOn, TerminatingParty terminatedBy, LocalDate endDate) {}

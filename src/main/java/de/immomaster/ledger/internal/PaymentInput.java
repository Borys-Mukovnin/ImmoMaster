package de.immomaster.ledger.internal;

import de.immomaster.common.iban.ValidIban;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A payment as entered by the clerk (UC-07 step 1), validated on the server with German field
 * messages (BR-11). The payment form (#16) binds to it.
 *
 * @param paymentDate date of the payment
 * @param amount amount in euros, greater than 0, at most 2 decimals
 * @param payerIban IBAN of the payer, optional (cash), valid check digits (BR-06)
 * @param remittanceInfo remittance information (Verwendungszweck), optional
 * @param leaseId the lease the clerk confirmed or chose (UC-07 step 2); null leaves it open
 */
public record PaymentInput(
    @NotNull(message = "Bitte das Zahlungsdatum angeben.") LocalDate paymentDate,
    @NotNull(message = "Bitte einen Betrag angeben.")
        @Positive(message = "Der Betrag muss größer als 0 sein.")
        @Digits(integer = 12, fraction = 2, message = "Bitte höchstens 2 Nachkommastellen angeben.")
        BigDecimal amount,
    @ValidIban String payerIban,
    @Size(max = 500, message = "Der Verwendungszweck darf höchstens 500 Zeichen lang sein.")
        String remittanceInfo,
    Long leaseId) {}

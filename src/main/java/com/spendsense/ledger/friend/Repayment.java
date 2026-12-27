package com.spendsense.ledger.friend;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A repayment to record. Without {@code txnId} it was not seen on an account, such as cash. */
public record Repayment(
        @NotNull Long friendId,
        Long txnId,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull LocalDate settledOn,
        String note
) {
}

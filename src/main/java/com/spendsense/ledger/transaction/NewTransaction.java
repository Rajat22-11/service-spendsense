package com.spendsense.ledger.transaction;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A row the user enters, such as a cash payment. */
public record NewTransaction(
        @NotNull Kind kind,
        @NotNull Direction direction,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull LocalDate txnDate,
        Long accountId,
        Long categoryId,
        String counterpartyName,
        String counterpartyVpa,
        String referenceNo,
        String note
) {
}

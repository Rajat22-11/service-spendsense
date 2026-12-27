package com.spendsense.ledger.transaction;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Fields that are null stay as they are. An empty note removes the note. */
public record TransactionChange(
        @NotNull Long version,
        Kind kind,
        Status status,
        Long categoryId,
        String note,
        @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        Direction direction,
        LocalDate txnDate,
        Long accountId,
        String counterpartyName,
        String counterpartyVpa,
        String referenceNo
) {
    /** Whether it touches what the bank reported. Only manual rows allow that. */
    boolean changesFacts() {
        return amount != null || direction != null || txnDate != null || accountId != null
                || counterpartyName != null || counterpartyVpa != null || referenceNo != null;
    }
}

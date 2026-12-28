package com.spendsense.ledger.transaction;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One row of earlier records. {@code importKey} names it, so that sending it again adds nothing. */
public record ImportRow(
        @NotBlank @Size(max = 100) String importKey,
        @NotNull Kind kind,
        @NotNull Direction direction,
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull LocalDate txnDate,
        Long accountId,
        Long categoryId,
        String counterpartyName,
        String note
) {
    /** No event key starts like this. */
    String dedupeKey() {
        return "import:" + importKey;
    }
}

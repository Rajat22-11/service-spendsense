package com.spendsense.ledger.account;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.LocalDate;

/** An account the user creates. {@code last4} is required except for cash. */
public record NewAccount(
        @NotBlank String bank,
        @NotNull Instrument instrument,
        @Pattern(regexp = "\\d{4}", message = "must be 4 digits") String last4,
        @NotBlank String name,
        @Digits(integer = 12, fraction = 2) BigDecimal openingBalance,
        LocalDate openingDate
) {
}

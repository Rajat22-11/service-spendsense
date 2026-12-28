package com.spendsense.ledger.account;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Fields that are null stay as they are. */
public record AccountChange(
        @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String name,
        @Digits(integer = 12, fraction = 2) BigDecimal openingBalance,
        LocalDate openingDate
) {
}

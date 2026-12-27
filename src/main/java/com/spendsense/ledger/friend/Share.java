package com.spendsense.ledger.friend;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record Share(@NotNull Long friendId,
                    @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount) {
}

package com.spendsense.ledger.common;

import java.math.BigDecimal;
import java.util.stream.Stream;

public final class Money {

    private Money() {
    }

    /** Zero for no amounts. */
    public static BigDecimal sum(Stream<BigDecimal> amounts) {
        return amounts.reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}

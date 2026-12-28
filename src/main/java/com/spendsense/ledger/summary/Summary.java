package com.spendsense.ledger.summary;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/** {@code invested} is debits minus credits of investments. {@code friendsOwe} is as of now; everything else is about the month. */
public record Summary(YearMonth month, BigDecimal spent, BigDecimal refunds, BigDecimal netSpend, BigDecimal income,
                      BigDecimal invested, List<CategorySpend> byCategory, long newCount, BigDecimal friendsOwe) {

    /** Id and name are null for expenses without a category. */
    public record CategorySpend(Long categoryId, String name, BigDecimal spent) {
    }
}

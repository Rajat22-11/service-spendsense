package com.spendsense.ledger.transaction;

import java.time.YearMonth;

/** Each part is optional. */
public record TransactionFilter(YearMonth month, Status status, Kind kind, Long accountId, Long categoryId) {
}

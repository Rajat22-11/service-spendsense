package com.spendsense.ledger.friend;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One line of a friend's history: a share of an expense or a repayment. */
public record HistoryItem(Type type, Long id, Long txnId, LocalDate date, BigDecimal amount, String note) {

    public enum Type { SHARE, SETTLEMENT }
}

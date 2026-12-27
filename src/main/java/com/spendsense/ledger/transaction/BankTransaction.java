package com.spendsense.ledger.transaction;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** What a bank event says about a transaction. */
public record BankTransaction(
        String dedupeKey,
        Long accountId,
        Kind kind,
        Direction direction,
        Channel channel,
        BigDecimal amount,
        LocalDate txnDate,
        Instant occurredAt,
        String counterpartyName,
        String counterpartyVpa,
        String referenceNo,
        String ruleId,
        String matchedText
) {
    /** Keeps names, VPAs and references out of logs. */
    @Override
    public String toString() {
        return "BankTransaction[" + kind + "]";
    }
}

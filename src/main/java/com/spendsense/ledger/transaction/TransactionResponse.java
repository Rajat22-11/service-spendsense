package com.spendsense.ledger.transaction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public record TransactionResponse(
        Long id,
        Kind kind,
        Direction direction,
        Status status,
        Source source,
        BigDecimal amount,
        LocalDate txnDate,
        OffsetDateTime occurredAt,
        Channel channel,
        Long accountId,
        Long categoryId,
        String counterpartyName,
        String counterpartyVpa,
        String referenceNo,
        String note,
        long version
) {
    static TransactionResponse from(Transaction row) {
        return new TransactionResponse(row.getId(), row.getKind(), row.getDirection(), row.getStatus(),
                row.getSource(), row.getAmount(), row.getTxnDate(),
                // Written in the zone set by spring.jackson.time-zone.
                row.getOccurredAt() == null ? null : row.getOccurredAt().atOffset(ZoneOffset.UTC),
                row.getChannel(), row.getAccountId(), row.getCategoryId(), row.getCounterpartyName(),
                row.getCounterpartyVpa(), row.getReferenceNo(), row.getNote(), row.getVersion());
    }
}

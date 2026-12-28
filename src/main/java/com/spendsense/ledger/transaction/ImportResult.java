package com.spendsense.ledger.transaction;

import java.util.List;

/** For a dry run the counts and outcomes are what a real run would give. */
public record ImportResult(long imported, long alreadyImported, long matchedBankRow, List<Row> rows,
                           List<Long> unmatchedBankTransactionIds) {

    public enum Outcome { IMPORTED, ALREADY_IMPORTED, MATCHED_BANK_ROW }

    /** The id is null for a row that a dry run would store. */
    public record Row(String importKey, Outcome outcome, Long transactionId) {
    }
}

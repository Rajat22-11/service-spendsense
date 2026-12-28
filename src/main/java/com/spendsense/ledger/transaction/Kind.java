package com.spendsense.ledger.transaction;

/** What a row means for the user's money. */
public enum Kind {
    EXPENSE, INCOME, REFUND,
    /** Moves money between the user's own accounts, so it counts nowhere. */
    TRANSFER,
    /** Money put into or taken out of investments. It is neither spending nor income. */
    INVESTMENT;

    public boolean allows(Direction direction) {
        return switch (this) {
            case EXPENSE -> direction == Direction.DEBIT;
            case INCOME, REFUND -> direction == Direction.CREDIT;
            case TRANSFER, INVESTMENT -> true;
        };
    }
}

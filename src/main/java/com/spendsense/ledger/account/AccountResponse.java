package com.spendsense.ledger.account;

import java.math.BigDecimal;
import java.time.LocalDate;

/** {@code balance} is null for a credit card. */
public record AccountResponse(Long id, String name, String bank, Instrument instrument, String last4,
                              String cardProduct, BigDecimal openingBalance, LocalDate openingDate,
                              BigDecimal balance) {

    /** @param movement credits minus debits since the opening date */
    static AccountResponse from(Account account, BigDecimal movement) {
        BigDecimal balance = account.getInstrument() == Instrument.CREDIT_CARD
                ? null : account.getOpeningBalance().add(movement);
        return new AccountResponse(account.getId(), account.getName(), account.getBank(), account.getInstrument(),
                account.getLast4(), account.getCardProduct(), account.getOpeningBalance(), account.getOpeningDate(),
                balance);
    }
}

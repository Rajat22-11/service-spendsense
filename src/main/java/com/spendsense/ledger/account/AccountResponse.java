package com.spendsense.ledger.account;

public record AccountResponse(Long id, String name, String bank, Instrument instrument, String last4,
                              String cardProduct) {

    static AccountResponse from(Account account) {
        return new AccountResponse(account.getId(), account.getName(), account.getBank(), account.getInstrument(),
                account.getLast4(), account.getCardProduct());
    }
}

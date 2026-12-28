package com.spendsense.ledger.account;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Getter
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String name;
    private String bank;
    @Enumerated(EnumType.STRING)
    private Instrument instrument;
    private String last4;
    private String cardProduct;
    private BigDecimal openingBalance = BigDecimal.ZERO;
    private LocalDate openingDate;

    protected Account() {
    }

    Account(Long userId, String bank, Instrument instrument, String last4, String cardProduct) {
        String kind = cardProduct != null ? cardProduct
                : instrument == Instrument.CREDIT_CARD ? "Credit card" : "Account";
        this.userId = userId;
        this.name = String.join(" ", bank, kind, last4);
        this.bank = bank;
        this.instrument = instrument;
        this.last4 = last4;
        this.cardProduct = cardProduct;
    }

    Account(Long userId, NewAccount account) {
        this.userId = userId;
        this.name = account.name().strip();
        this.bank = account.bank().strip();
        this.instrument = account.instrument();
        this.last4 = account.last4();
        change(new AccountChange(null, account.openingBalance(), account.openingDate()));
    }

    void change(AccountChange change) {
        if (change.name() != null) {
            name = change.name().strip();
        }
        if (change.openingBalance() != null) {
            openingBalance = change.openingBalance().setScale(2);
        }
        if (change.openingDate() != null) {
            openingDate = change.openingDate();
        }
    }
}

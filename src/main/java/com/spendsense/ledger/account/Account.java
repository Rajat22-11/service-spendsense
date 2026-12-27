package com.spendsense.ledger.account;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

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

    void rename(String name) {
        this.name = name;
    }
}

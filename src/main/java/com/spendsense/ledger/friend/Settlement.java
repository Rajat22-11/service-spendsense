package com.spendsense.ledger.friend;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Money a friend paid back, in cash or through a credit on the user's account. */
@Entity
@Getter
public class Settlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private Long friendId;
    private Long txnId;
    private BigDecimal amount;
    private LocalDate settledOn;
    private String note;

    protected Settlement() {
    }

    Settlement(Long userId, Repayment repayment) {
        this.userId = userId;
        this.friendId = repayment.friendId();
        this.txnId = repayment.txnId();
        this.amount = repayment.amount();
        this.settledOn = repayment.settledOn();
        this.note = repayment.note();
    }
}

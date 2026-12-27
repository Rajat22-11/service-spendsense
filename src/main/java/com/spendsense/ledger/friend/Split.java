package com.spendsense.ledger.friend;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.math.BigDecimal;

/** A friend's share of an expense. */
@Entity
@Getter
public class Split {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private Long txnId;
    private Long friendId;
    private BigDecimal amount;

    protected Split() {
    }

    Split(Long userId, Long txnId, Long friendId, BigDecimal amount) {
        this.userId = userId;
        this.txnId = txnId;
        this.friendId = friendId;
        this.amount = amount;
    }
}
